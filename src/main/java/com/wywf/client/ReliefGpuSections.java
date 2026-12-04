package com.wywf.client;

import java.util.Arrays;
import java.util.function.BiConsumer;
import java.util.function.Function;

// contiguous chunk ranges let each renderer keep unchanged GPU buffers across mesh revisions
final class ReliefGpuSections {
    static final int CHUNKS_PER_BUFFER = 64;

    private ReliefGpuSections() {}

    static <T> void update(ReliefGpuGeometry.Part part, T[] batches, Function<T, int[]> previousWords,
                           BiConsumer<T, ReliefGpuGeometry.Part> replace) {
        int[] offsets = part.offsets();
        int chunks = offsets.length - 1;
        int stride = ReliefGpuGeometry.WORDS;
        for (int section = 0; section < batches.length; section++) {
            T batch = batches[section];
            int firstChunk = section * CHUNKS_PER_BUFFER;
            int lastChunk = Math.min(chunks, firstChunk + CHUNKS_PER_BUFFER);
            int start = offsets[firstChunk], end = offsets[lastChunk];
            int[] previous = previousWords.apply(batch);
            if (start == end) {
                if (previous != null) replace.accept(batch, null);
                continue;
            }
            // every packed face includes its coordinates, so identical words also preserve chunk boundaries
            if (previous != null && Arrays.equals(previous, 0, previous.length,
                    part.data(), start * stride, end * stride)) continue;
            int[] values = Arrays.copyOfRange(part.data(), start * stride, end * stride);
            int[] localOffsets = new int[lastChunk - firstChunk + 1];
            for (int index = 0; index < localOffsets.length; index++)
                localOffsets[index] = offsets[firstChunk + index] - start;
            replace.accept(batch, new ReliefGpuGeometry.Part(values, end - start, localOffsets));
        }
    }
}
