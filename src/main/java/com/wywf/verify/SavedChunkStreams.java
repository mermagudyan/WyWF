package com.wywf.verify;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

final class SavedChunkStreams {
    private static final int SECTOR_BYTES = 4096;
    private static final int EXTERNAL = 128;

    record Chunk(int format, InputStream payload) implements AutoCloseable {
        @Override public void close() throws IOException { payload.close(); }
    }

    static Chunk open(Path directory, int x, int z) throws IOException {
        if (directory == null) return null;
        Path region = directory.resolve("r." + (x >> 5) + "." + (z >> 5) + ".mca");
        if (!Files.isRegularFile(region, LinkOption.NOFOLLOW_LINKS)) return null;
        try (var file = FileChannel.open(region)) {
            ByteBuffer location = ByteBuffer.allocate(4);
            if (!readFully(file, location, 4L * ((x & 31) + (z & 31) * 32))) return null;
            int entry = location.getInt(0), offset = entry >>> 8, sectors = entry & 255;
            if (offset < 2 || sectors == 0) return null;
            long start = (long) offset * SECTOR_BYTES;
            ByteBuffer header = ByteBuffer.allocate(5);
            if (!readFully(file, header, start)) return null;
            int length = header.getInt(0) - 1;
            int format = header.get(4) & 255;
            if ((format & EXTERNAL) != 0) {
                if (length != 0) return null;
                Path external = directory.resolve("c." + x + "." + z + ".mcc");
                if (!Files.isRegularFile(external, LinkOption.NOFOLLOW_LINKS)) return null;
                return new Chunk(format & ~EXTERNAL, Files.newInputStream(external, LinkOption.NOFOLLOW_LINKS));
            }
            if (length < 1 || length > sectors * SECTOR_BYTES - 5) return null;
            ByteBuffer payload = ByteBuffer.allocate(length);
            if (!readFully(file, payload, start + 5)) return null;
            return new Chunk(format, new ByteArrayInputStream(payload.array()));
        }
    }

    private static boolean readFully(FileChannel file, ByteBuffer buffer, long position) throws IOException {
        while (buffer.hasRemaining()) {
            int read = file.read(buffer, position);
            if (read <= 0) return false;
            position += read;
        }
        return true;
    }

    private SavedChunkStreams() {}
}
