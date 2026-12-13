package dev.froyln.kobby.cache;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

final class CacheRetention {
    private static final Pattern PROFILE = Pattern.compile("[0-9a-f]{64}");
    private static final long WRITE_HEADROOM = 2L * 1024 * 1024;

    private final File root;
    private final long maxBytes;
    private final boolean valid;
    private long bytes;
    private boolean warned;

    CacheRetention(File root, long maxBytes) {
        this.root = root;
        this.maxBytes = maxBytes;
        File parent = root.getParentFile();
        boolean safe = !Files.isSymbolicLink(parent.toPath()) && !Files.isSymbolicLink(root.toPath());
        long measured = maxBytes;
        if (!safe) {
            System.err.println("[Kobby] Cache root is a symbolic link; persistent cache is disabled.");
        } else {
            try {
                measured = prune(root, Math.max(0L, maxBytes - WRITE_HEADROOM - 1L));
            } catch (IOException | SecurityException e) {
                safe = false;
                System.err.println("[Kobby] Could not inspect cache; persistence is disabled: " + e.getMessage());
            }
        }
        this.valid = safe;
        this.bytes = measured;
    }

    synchronized boolean isValid() {
        return valid;
    }

    boolean isSafeDirectory(File directory) {
        try {
            Path base = root.getAbsoluteFile().toPath().normalize();
            Path target = directory.getAbsoluteFile().toPath().normalize();
            if (!target.startsWith(base) || !target.toFile().getCanonicalFile().toPath()
                    .startsWith(base.toFile().getCanonicalFile().toPath())) {
                return false;
            }
            Path current = base;
            for (Path part : base.relativize(target)) {
                current = current.resolve(part);
                if (Files.isSymbolicLink(current)) {
                    return false;
                }
            }
            return !Files.isSymbolicLink(target.resolve("region"));
        } catch (IOException e) {
            return false;
        }
    }

    synchronized boolean canSave() {
        if (valid && bytes < maxBytes - WRITE_HEADROOM) {
            return true;
        }
        if (!warned) {
            warned = true;
            System.err.println("[Kobby] Terrain cache limit reached; new chunks will not persist until old cache data is pruned.");
        }
        return false;
    }

    synchronized void recordSizeChange(long change) {
        bytes = Math.max(0L, bytes + change);
    }

    static boolean canonicalInt(String text) {
        try {
            return Integer.toString(Integer.parseInt(text)).equals(text);
        } catch (NumberFormatException invalid) {
            return false;
        }
    }

    static boolean regionName(String name) {
        String[] parts = name.split("\\.", -1);
        return parts.length == 4 && "r".equals(parts[0]) && "mca".equals(parts[3])
                && canonicalInt(parts[1]) && canonicalInt(parts[2]);
    }

    private static long prune(File root, long maxBytes) throws IOException {
        List<Region> regions = new ArrayList<>();
        Path rootPath = root.toPath();
        if (Files.notExists(rootPath)) {
            return 0L;
        }
        Files.walkFileTree(rootPath, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                    Path relative = rootPath.relativize(file);
                    if (attributes.isRegularFile() && relative.getNameCount() == 4
                            && PROFILE.matcher(relative.getName(0).toString()).matches()
                            && canonicalInt(relative.getName(1).toString())
                            && "region".equals(relative.getName(2).toString())
                            && regionName(file.getFileName().toString())) {
                        regions.add(new Region(file.toFile(), attributes.size(), attributes.lastModifiedTime().toMillis()));
                    }
                    return FileVisitResult.CONTINUE;
                }
        });

        long total = 0L;
        for (Region region : regions) {
            total = total > Long.MAX_VALUE - region.size ? Long.MAX_VALUE : total + region.size;
        }
        if (total <= maxBytes) {
            return total;
        }

        regions.sort(Comparator.comparingLong(region -> region.modified));
        for (Region region : regions) {
            if (total <= maxBytes) {
                break;
            }
            try {
                if (Files.deleteIfExists(region.file.toPath())) {
                    total -= region.size;
                }
            } catch (IOException e) {
                System.err.println("[Kobby] Could not prune " + region.file + ": " + e.getMessage());
            }
        }
        return total;
    }

    private static final class Region {
        private final File file;
        private final long size;
        private final long modified;

        private Region(File file, long size, long modified) {
            this.file = file;
            this.size = size;
            this.modified = modified;
        }
    }
}
