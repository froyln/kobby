package dev.froyln.kobby.cache;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

import static org.junit.Assert.*;

public class ChunkStorageTest {
    @Test
    public void flushWaitsForActiveAndQueuedSaves() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger written = new AtomicInteger();
        ChunkStorage.enqueueSave("fixture-active", null, () -> {
            started.countDown();
            await(release);
            written.incrementAndGet();
        });
        FutureTask<Void> flush = new FutureTask<>(() -> { ChunkStorage.flush(); return null; });
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            for (int i = 0; i < 1000; i++) {
                ChunkStorage.enqueueSave("fixture-" + i, null, written::incrementAndGet);
            }
            Thread waiter = new Thread(flush);
            waiter.setDaemon(true);
            waiter.start();
            assertFalse(flush.isDone());
        } finally {
            release.countDown();
        }
        flush.get(10, TimeUnit.SECONDS);
        assertEquals(1001, written.get());
    }

    @Test
    public void aFailedSaveDoesNotSkipTheRemainingQueue() {
        AtomicInteger written = new AtomicInteger();
        ChunkStorage.enqueueSave("fixture-failure", null, () -> { throw new IllegalStateException("expected fixture failure"); });
        ChunkStorage.enqueueSave("fixture-after-failure", null, written::incrementAndGet);
        assertFalse(ChunkStorage.flush());
        assertEquals(1, written.get());
        assertTrue(ChunkStorage.flush());
    }

    @Test
    public void flushPreservesInterruptWithoutAbandoningAcceptedSaves() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ChunkStorage.enqueueSave("fixture-interrupted", null, () -> { started.countDown(); await(release); });
        FutureTask<Boolean> flush = new FutureTask<>(() -> {
            Thread.currentThread().interrupt();
            ChunkStorage.flush();
            return Thread.currentThread().isInterrupted();
        });
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            Thread waiter = new Thread(flush);
            waiter.setDaemon(true);
            waiter.start();
        } finally {
            release.countDown();
        }
        assertTrue(flush.get(10, TimeUnit.SECONDS));
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Test public void flushReportsQueueEvictionOnce() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger writes = new AtomicInteger();
        ChunkStorage.enqueueSave("held", null, () -> { started.countDown(); await(release); });
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            for (int i = 0; i < 1025; i++) ChunkStorage.enqueueSave("queued-" + i, null, writes::incrementAndGet);
        } finally {
            release.countDown();
        }
        assertFalse(ChunkStorage.flush());
        assertEquals(1024, writes.get());
        assertTrue(ChunkStorage.flush());
    }

    @Test public void flushReportsSkippedWritesAtDiskLimit() throws Exception {
        net.minecraft.init.Bootstrap.register();
        java.io.File root = java.nio.file.Files.createTempDirectory("kobby-limit").toFile();
        try {
            ChunkStorage storage = new ChunkStorage(root, new CacheRetention(root, 1), null);
            storage.save(null, new net.minecraft.world.chunk.Chunk(null, 0, 0));
            assertFalse(ChunkStorage.flush());
            assertTrue(ChunkStorage.flush());
        } finally {
            java.nio.file.Files.delete(root.toPath());
        }
    }

    @Test public void scanBatchesCoverEachColumnExactlyOnceThroughRadius128() {
        it.unimi.dsi.fastutil.longs.LongOpenHashSet visited = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (int radius = 0; radius <= 128; radius++) {
            for (int i = 0; i < Math.max(1, 8 * radius); i++) {
                long key = ChunkStorage.ringPosition(-55, 12, radius, i);
                assertTrue(ChunkCache.withinDistance(key, -55, 12, radius));
                assertTrue(visited.add(key));
            }
            assertEquals((2 * radius + 1) * (2 * radius + 1), visited.size());
        }
    }
}
