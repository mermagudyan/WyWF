package com.wywf.verify;

import com.wywf.core.DimensionSpace;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

public final class SavedRegions {
    private SavedRegions() {}

    static Path folder(Path world, DimensionSpace dimension) throws IOException {
        String id = dimension.id.substring("minecraft:".length());
        Path modern = world.resolve("dimensions/minecraft").resolve(id).resolve("region");
        Path legacy = switch (dimension) {
            case OVERWORLD -> world.resolve("region");
            case NETHER -> world.resolve("DIM-1/region");
            case END -> world.resolve("DIM1/region");
        };
        if (inside(world, modern) && Files.isDirectory(modern)) return modern;
        return inside(world, legacy) ? legacy : modern;
    }

    static boolean regularFile(Path world, Path file) throws IOException {
        return Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && inside(world, file);
    }

    private static boolean inside(Path world, Path path) throws IOException {
        if (!path.normalize().startsWith(world.normalize())) return false;
        Path current = world;
        for (Path component : world.relativize(path)) {
            current = current.resolve(component);
            if (Files.isSymbolicLink(current)) return false;
        }
        return !Files.exists(path) || path.toRealPath().startsWith(world.toRealPath());
    }

    public static boolean hasDatapacks(Path world) {
        Path packs = world.resolve("datapacks");
        if (!Files.isDirectory(packs)) return false;
        try (var entries = Files.list(packs)) {
            return !inside(world, packs) || entries.findAny().isPresent();
        } catch (IOException unavailable) {
            return true;
        }
    }

    static boolean hasTerrain(Path world) throws IOException {
        for (var dimension : DimensionSpace.values()) {
            Path folder = folder(world, dimension);
            if (!Files.isDirectory(folder) || !inside(world, folder)) continue;
            try (var regions = Files.newDirectoryStream(folder, "r.*.*.mca")) {
                for (Path region : regions)
                    if (Files.isRegularFile(region, LinkOption.NOFOLLOW_LINKS)) return true;
            }
        }
        return false;
    }

    public static Set<Long> chunks(Path world, DimensionSpace dimension, SurfaceWindow window) {
        try { return readChunks(world, dimension, window); }
        catch (IOException error) { throw new java.io.UncheckedIOException(error); }
    }

    private static Set<Long> readChunks(Path world, DimensionSpace dimension, SurfaceWindow window) throws IOException {
        Path folder = folder(world, dimension);
        if (!inside(world, folder)) return Set.of();
        int minX = window.x() >> 4, minZ = window.z() >> 4;
        int maxX = (window.x() + window.width() - 1) >> 4, maxZ = (window.z() + window.height() - 1) >> 4;
        var found = new HashSet<Long>();
        ByteBuffer header = ByteBuffer.allocate(4096);
        for (int rz = minZ >> 5; rz <= maxZ >> 5; rz++) for (int rx = minX >> 5; rx <= maxX >> 5; rx++) {
            Path region = folder.resolve("r." + rx + "." + rz + ".mca");
            if (!Files.isRegularFile(region, LinkOption.NOFOLLOW_LINKS)) continue;
            header.clear();
            try (var channel = FileChannel.open(region)) {
                while (header.hasRemaining() && channel.read(header) > 0) {}
            }
            int firstX = Math.max(minX, rx << 5), firstZ = Math.max(minZ, rz << 5);
            int lastX = Math.min(maxX, (rx << 5) + 31), lastZ = Math.min(maxZ, (rz << 5) + 31);
            for (int z = firstZ; z <= lastZ; z++) for (int x = firstX; x <= lastX; x++) {
                int entry = ((z & 31) * 32 + (x & 31)) * Integer.BYTES;
                if (entry + Integer.BYTES <= header.position() && header.getInt(entry) != 0)
                    found.add(SurfaceCache.key(x << 4, z << 4));
            }
        }
        return Set.copyOf(found);
    }

    static Path readFolder(Path world, DimensionSpace dimension) {
        try {
            Path folder = folder(world, dimension);
            return inside(world, folder) ? folder : null;
        } catch (IOException unavailable) {
            return null;
        }
    }
}
