package com.wywf.client;

import com.wywf.WYWFClient;
import com.wywf.core.DimensionSpace;
import com.wywf.map.StructureLayers;
import com.wywf.verify.SurfaceCache;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class AtlasHistory {
    private static final int RECORD_BYTES = Byte.BYTES + Long.BYTES;
    static final int LOADED = 0x80, PLAYER_COLUMN = 0x40;

    record Entry(long position, int flag) {}
    record Chunks(Set<Long> loaded, Set<Long> legacyWalked, Map<Long, BitSet> columns) {}

    static Path index(Path directory) {
        return directory.resolve("wywf/visited-chunks.bin");
    }

    static Chunks read(Path index, DimensionSpace dimension) {
        var loaded = new HashSet<Long>();
        var walked = new HashSet<Long>();
        var columns = new HashMap<Long, BitSet>();
        try {
            if (Files.isRegularFile(index)) {
                try (var stream = new DataInputStream(new BufferedInputStream(Files.newInputStream(index)))) {
                    while (true) {
                        int kind = stream.readUnsignedByte();
                        long key = stream.readLong();
                        if ((kind & ~(LOADED | PLAYER_COLUMN)) != dimension.ordinal()) continue;
                        if ((kind & PLAYER_COLUMN) != 0) {
                            int x = (int)(key >> 32), z = (int)key;
                            loaded.add(SurfaceCache.key(x, z));
                            addColumn(columns, x, z);
                        } else {
                            loaded.add(key);
                            if ((kind & LOADED) == 0) walked.add(key);
                        }
                    }
                } catch (EOFException end) {
                    // a truncated last entry leaves all earlier entries usable
                }
            }
        } catch (IOException error) {
            WYWFClient.LOGGER.debug("Could not restore WyWF map history", error);
        }
        return new Chunks(Set.copyOf(loaded), Set.copyOf(walked), Map.copyOf(columns));
    }

    static void append(Path index, DimensionSpace dimension, List<Entry> entries) throws IOException {
        if (entries.isEmpty()) return;
        Files.createDirectories(index.getParent());
        try (var file = FileChannel.open(index, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            long length = file.size();
            long complete = length - length % RECORD_BYTES;
            // Keep every complete record and remove a partial tail left by an interrupted write.
            if (complete != length) file.truncate(complete);
            file.position(complete);
            var buffer = ByteBuffer.allocate(Math.min(entries.size(), 512) * RECORD_BYTES);
            try {
                for (var entry : entries) {
                    if (!buffer.hasRemaining()) flush(file, buffer);
                    buffer.put((byte) (dimension.ordinal() | entry.flag()));
                    buffer.putLong(entry.position());
                }
                flush(file, buffer);
            } catch (IOException error) {
                try { file.truncate(complete); }
                catch (IOException rollback) { error.addSuppressed(rollback); }
                throw error;
            }
        }
    }

    private static void flush(FileChannel file, ByteBuffer buffer) throws IOException {
        buffer.flip();
        while (buffer.hasRemaining()) file.write(buffer);
        buffer.clear();
    }

    static boolean addColumn(Map<Long, BitSet> columns, int x, int z) {
        var chunk = columns.computeIfAbsent(SurfaceCache.key(x, z), ignored -> new BitSet(256));
        int column = (z & 15) * 16 + (x & 15);
        if (chunk.get(column)) return false;
        chunk.set(column);
        return true;
    }

    static boolean visitedStructure(Set<Long> legacyWalked, Map<Long, BitSet> walked, StructureLayers.Marker marker) {
        if (!marker.verified() || legacyWalked.isEmpty() && walked.isEmpty()) return false;
        for (int z = marker.minZ() >> 4; z <= marker.maxZ() >> 4; z++) {
            for (int x = marker.minX() >> 4; x <= marker.maxX() >> 4; x++) {
                int baseX = x << 4, baseZ = z << 4;
                long key = SurfaceCache.key(baseX, baseZ);
                if (legacyWalked.contains(key)) return true;
                var columns = walked.get(key);
                if (columns == null) continue;
                int left = Math.max(0, marker.minX() - baseX), right = Math.min(15, marker.maxX() - baseX);
                int top = Math.max(0, marker.minZ() - baseZ), bottom = Math.min(15, marker.maxZ() - baseZ);
                for (int row = top; row <= bottom; row++) {
                    int point = columns.nextSetBit(row * 16 + left);
                    if (point >= 0 && point <= row * 16 + right) return true;
                }
            }
        }
        return false;
    }

    private AtlasHistory() {}
}
