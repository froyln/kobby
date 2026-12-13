package dev.froyln.kobby.cache;

import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.datafix.DataFixesManager;
import net.minecraft.world.MinecraftException;
import net.minecraft.world.chunk.Chunk;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class ChunkStorage {
    private static final Object REGION_IO_LOCK = new Object();
    private static final ThreadPoolExecutor IO = new ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(128), runnable -> {
                Thread thread = new Thread(runnable, "Kobby cache I/O");
                thread.setDaemon(true);
                return thread;
            });
    private static final PendingSaveQueue<Chunk> PENDING_SAVES = new PendingSaveQueue<>(1024);
    private static final Object SAVE_LOCK = new Object();
    private static final ExecutorService SAVE_IO = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "Kobby cache writer");
        thread.setDaemon(true);
        return thread;
    });
    private static volatile boolean warnedSaveBacklog;
    private static boolean saveDrainScheduled;
    private static boolean saveFailed;

    private long lastReadWarning;
    private final CachedChunkLoader loader;
    private final CacheRetention retention;
    private final File directory;
    private final FallbackWorld fallback;

    ChunkStorage(File directory, CacheRetention retention, FallbackWorld fallback) {
        this.directory = directory;
        this.fallback = fallback;
        this.retention = retention;
        this.loader = new CachedChunkLoader(directory, DataFixesManager.createFixer());
    }

    boolean canRecord() {
        return directory != null;
    }

    void save(WorldClient world, Chunk chunk) {
        if (!canRecord()) return;
        Runnable task = () -> {
            synchronized (REGION_IO_LOCK) {
                if (retention == null || !retention.canSave() || !loader.safeRegion(chunk.x, chunk.z)) {
                    synchronized (SAVE_LOCK) {
                        saveFailed = true;
                    }
                    return;
                }
                File region = new File(new File(directory, "region"),
                        "r." + (chunk.x >> 5) + "." + (chunk.z >> 5) + ".mca");
                long before = region.length();
                try {
                    loader.saveSnapshot(world, chunk);
                } catch (IOException | MinecraftException e) {
                    throw new IllegalStateException("Terrain snapshot write failed", e);
                } finally {
                    retention.recordSizeChange(region.length() - before);
                }
            }
        };
        enqueueSave(saveKey(chunk.x, chunk.z), chunk, task);
    }

    static void enqueueSave(String key, Chunk chunk, Runnable task) {
        synchronized (SAVE_LOCK) {
            if (PENDING_SAVES.offer(key, chunk, task)) {
                saveFailed = true;
                if (!warnedSaveBacklog) {
                    warnedSaveBacklog = true;
                    System.err.println("[Kobby] Cache save backlog is full; the oldest pending chunk save was dropped.");
                }
            }
            if (!saveDrainScheduled) {
                saveDrainScheduled = true;
                SAVE_IO.execute(ChunkStorage::drainSaves);
            }
        }
    }

    static boolean flush() {
        Future<?> drained = SAVE_IO.submit(ChunkStorage::drainSaves);
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    drained.get();
                    synchronized (SAVE_LOCK) {
                        boolean success = !saveFailed;
                        saveFailed = false;
                        return success;
                    }
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        } catch (ExecutionException e) {
            throw new IllegalStateException("Could not drain terrain cache saves", e.getCause());
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void drainSaves() {
        while (true) {
            Runnable task = PENDING_SAVES.poll();
            if (task != null) {
                try {
                    task.run();
                } catch (RuntimeException e) {
                    synchronized (SAVE_LOCK) {
                        saveFailed = true;
                    }
                    e.printStackTrace();
                }
                continue;
            }
            synchronized (SAVE_LOCK) {
                if (PENDING_SAVES.size() == 0) {
                    saveDrainScheduled = false;
                    return;
                }
            }
        }
    }

    private static boolean submitRead(Runnable work) {
        synchronized (IO) {
            // Reserve the last slot for the running scan to yield its continuation.
            if (IO.getQueue().remainingCapacity() <= 1) return false;
            IO.execute(work);
            return true;
        }
    }

    void load(WorldClient world, int x, int z, Object token) {
        if (!submitRead(() -> readColumn(world, x, z, token, false, 0))) {
            ChunkCache.loadDeferred(world, x, z, token);
        }
    }

    static long ringPosition(int centerX, int centerZ, int radius, int offset) {
        if (radius == 0) return ChunkPos.asLong(centerX, centerZ);
        int side = radius * 2;
        int delta = offset % side - radius;
        switch (offset / side) {
            case 0: return ChunkPos.asLong(centerX + delta, centerZ - radius);
            case 1: return ChunkPos.asLong(centerX + radius, centerZ + delta);
            case 2: return ChunkPos.asLong(centerX - delta, centerZ + radius);
            default: return ChunkPos.asLong(centerX - radius, centerZ - delta);
        }
    }

    boolean scan(WorldClient world, int centerX, int centerZ, int distance, int outerDistance, int generation, LongSet live) {
        return submitRead(new Runnable() {
            private int radius;
            private int offset;

            @Override
            public void run() {
                int limit = Math.max(distance, outerDistance);
                for (int i = 0; i < 64 && radius <= limit; i++) {
                    if (!ChunkCache.scanCurrent(world, generation)) return;
                    long key = ringPosition(centerX, centerZ, radius, offset);
                    scanColumn(world, ChunkCache.chunkX(key), ChunkCache.chunkZ(key), radius, distance,
                            outerDistance, generation, live);
                    if (++offset >= 8 * radius) {
                        offset = 0;
                        radius++;
                    }
                }
                if (radius <= limit) IO.execute(this);
            }
        });
    }

    boolean retry(WorldClient world, long key, int generation) {
        return submitRead(() -> {
            if (!ChunkCache.scanCurrent(world, generation)) return;
            int x = ChunkCache.chunkX(key);
            int z = ChunkCache.chunkZ(key);
            Object token = ChunkCache.beginLoad(world, x, z);
            boolean far = ChunkCache.needsFar(world, key, generation);
            if (token != null || far) readColumn(world, x, z, token, far, generation);
        });
    }

    private void scanColumn(WorldClient world, int x, int z, int radius, int distance,
                            int outerDistance, int generation, LongSet live) {
        if (!ChunkCache.scanCurrent(world, generation)) return;
        long key = ChunkPos.asLong(x, z);
        if (live.contains(key)) return;
        Object token = radius <= distance ? ChunkCache.beginLoad(world, x, z) : null;
        boolean far = radius > distance - 2 && radius <= outerDistance && ChunkCache.needsFar(world, key, generation);
        if (token == null && !far) return;
        readColumn(world, x, z, token, far, generation);
    }

    private void readColumn(WorldClient world, int x, int z, Object token, boolean far, int generation) {
        long key = ChunkPos.asLong(x, z);
        if (token != null && !ChunkCache.requestCurrent(world, key, token)) return;
        Chunk chunk = token == null ? ChunkCache.resident(world, key) : null;
        try {
            if (chunk == null) chunk = readSnapshot(world, x, z);
        } catch (IOException | RuntimeException failure) {
            long now = System.nanoTime();
            if (lastReadWarning == 0 || now - lastReadWarning >= TimeUnit.SECONDS.toNanos(30)) {
                lastReadWarning = now;
                System.err.println("[Kobby] Terrain read failed at " + x + "," + z + ": " + failure);
            }
            if (token != null) ChunkCache.retryLoad(world, key, token);
            if (far) ChunkCache.retryFar(world, key, generation);
            return;
        }
        if (token != null) publish(world, x, z, token, chunk);
        if (far) ChunkCache.farLoaded(world, key, generation, chunk == null ? 0 : DistantTerrain.sampleFar(chunk));
    }

    private String saveKey(int x, int z) {
        return directory.getAbsolutePath() + '|' + x + '|' + z;
    }

    Chunk readSnapshot(WorldClient world, int x, int z) throws IOException {
        Chunk chunk;
        try {
            chunk = canRecord() ? readRecorded(world, x, z) : null;
        } catch (TerrainNbt.InvalidTerrain | java.util.zip.ZipException | java.io.EOFException corrupt) {
            chunk = null;
        }
        if (chunk == null && ChunkCache.isFallbackEnabled()) return fallback.load(world, x, z, loader);
        return chunk;
    }

    private Chunk readRecorded(WorldClient world, int x, int z) throws IOException {
        synchronized (REGION_IO_LOCK) {
            if (!loader.safeRegion(x, z)) return null;
            Chunk pending = PENDING_SAVES.latest(saveKey(x, z));
            return pending == null ? (loader.isChunkGeneratedAt(x, z) ? loader.loadChunk(world, x, z) : null)
                    : ChunkCache.copySnapshot(world, pending);
        }
    }

    private static void publish(WorldClient world, int x, int z, Object token, Chunk chunk) {
        if (chunk != null) {
            ChunkCache.loaded(world, x, z, chunk, token);
        } else {
            ChunkCache.loadFailed(world, x, z, token);
        }
    }
}
