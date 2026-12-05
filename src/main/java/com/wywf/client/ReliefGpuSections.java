package com.wywf.client;

import java.util.Arrays;
import java.util.function.Function;

// contiguous chunk ranges let each renderer keep unchanged GPU buffers across mesh revisions
final class ReliefGpuSections {
    static final int CHUNKS_PER_BUFFER = 64;

    private ReliefGpuSections() {}

    record Signature(long words, int instances, int[] offsets) {
        boolean matches(Signature other) {
            return other != null && words == other.words && instances == other.instances
                    && Arrays.equals(offsets, other.offsets);
        }
    }

    @FunctionalInterface
    interface Replace<T> {
        void apply(T target, ReliefGpuGeometry.Part section, Signature signature);
    }

    static <T> void update(ReliefGpuGeometry.Part part, T[] batches, Function<T, Signature> previous,
                           Replace<T> replace) {
        int[] offsets = part.offsets();
        int chunks = offsets.length - 1;
        int stride = ReliefGpuGeometry.WORDS;
        for (int section = 0; section < batches.length; section++) {
            T batch = batches[section];
            int firstChunk = section * CHUNKS_PER_BUFFER;
            int lastChunk = Math.min(chunks, firstChunk + CHUNKS_PER_BUFFER);
            int start = offsets[firstChunk], end = offsets[lastChunk];
            Signature old = previous.apply(batch);
            if (start == end) {
                if (old != null) replace.apply(batch, null, null);
                continue;
            }
            int[] localOffsets = new int[lastChunk - firstChunk + 1];
            for (int index = 0; index < localOffsets.length; index++)
                localOffsets[index] = offsets[firstChunk + index] - start;
            long hash = 0xcbf29ce484222325L;
            for (int index = start * stride; index < end * stride; index++)
                hash = (hash ^ Integer.toUnsignedLong(part.data()[index])) * 0x100000001b3L;
            Signature signature = new Signature(hash, end - start, localOffsets);
            if (signature.matches(old)) continue;
            int[] values = Arrays.copyOfRange(part.data(), start * stride, end * stride);
            replace.apply(batch, new ReliefGpuGeometry.Part(values, end - start, localOffsets), signature);
        }
    }
}
