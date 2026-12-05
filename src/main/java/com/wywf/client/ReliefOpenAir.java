package com.wywf.client;

import com.wywf.verify.ReliefTile;
import it.unimi.dsi.fastutil.ints.Int2ByteOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;

import java.util.Arrays;
import java.util.BitSet;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

final class ReliefOpenAir {
    static final int CAVE_FOG_DISTANCE = 8;

    record Exposure(long[] shallow, BitSet deep, int depthStride, Int2ByteOpenHashMap caveDistances) {
        Exposure(long[] shallow, BitSet deep, int depthStride) {
            this(shallow, deep, depthStride, new Int2ByteOpenHashMap());
        }

        void markChanges(Exposure prior, boolean[] dirty, int side) {
            if (depthStride != prior.depthStride) {
                Arrays.fill(dirty, true);
                return;
            }
            int tileSide = side / 16;
            for (int cell = 0; cell < shallow.length; cell++) {
                if (shallow[cell] != prior.shallow[cell]) markColumn(dirty, side, tileSide, cell);
            }
            for (var entry : caveDistances.int2ByteEntrySet()) {
                if (prior.caveDistances.get(entry.getIntKey()) != entry.getByteValue())
                    markColumn(dirty, side, tileSide, entry.getIntKey() / depthStride);
            }
            for (var entry : prior.caveDistances.int2ByteEntrySet()) {
                if (!caveDistances.containsKey(entry.getIntKey()))
                    markColumn(dirty, side, tileSide, entry.getIntKey() / depthStride);
            }
            if (deep.isEmpty() && prior.deep.isEmpty()) return;
            var differences = (BitSet) deep.clone();
            differences.xor(prior.deep);
            int below = depthStride - ReliefTile.DEPTH;
            for (int at = differences.nextSetBit(0); at >= 0;) {
                int cell = at / below;
                markColumn(dirty, side, tileSide, cell);
                at = differences.nextSetBit((cell + 1) * below);
            }
        }

        private static void markColumn(boolean[] dirty, int side, int tileSide, int cell) {
            int x = cell % side, z = cell / side;
            // a corner can read neighboring air across two blocks and a diagonal chunk boundary
            for (int cz = Math.max(0, z - 2) >> 4; cz <= Math.min(side - 1, z + 2) >> 4; cz++) {
                for (int cx = Math.max(0, x - 2) >> 4; cx <= Math.min(side - 1, x + 2) >> 4; cx++)
                    dirty[cz * tileSide + cx] = true;
            }
        }
    }

    Exposure exposure() {
        return new Exposure(connected, deepConnected, depthStride, caveDistances);
    }

    private final ReliefTile[] tiles;
    private final int side, tileSide, depthStride;
    private final int[] heights;
    private final long[] air;
    private final long[] connected;
    private final BitSet deepConnected = new BitSet();
    private final Int2ByteOpenHashMap caveDistances = new Int2ByteOpenHashMap();

    ReliefOpenAir(ReliefTile[] tiles, int tileSide, BooleanSupplier cancelled) {
        this.tiles = tiles;
        this.tileSide = tileSide;
        side = tileSide * 16;
        heights = new int[side * side];
        Arrays.fill(heights, Integer.MAX_VALUE);
        air = new long[heights.length];
        connected = new long[heights.length];
        var pending = new IntArrayFIFOQueue();
        int maxDepth = ReliefTile.DEPTH;
        for (int chunk = 0; chunk < tiles.length; chunk++) {
            if (cancelled.getAsBoolean()) throw new CancellationException();
            var tile = tiles[chunk];
            if (tile == null || tile.ground() == null) continue;
            int start = chunk / tileSide * 16 * side + chunk % tileSide * 16;
            for (int col = 0; col < 256; col++) {
                if (tile.colors()[col] == 0) continue;
                int cell = start + (col >> 4) * side + (col & 15);
                heights[cell] = tile.heights()[col];
                if (tile.sampledAir() != null) air[cell] = tile.sampledAir()[col];
                maxDepth = Math.max(maxDepth, tile.depth(col));
            }
        }
        depthStride = maxDepth;
        for (int z = 0; z < side; z++) {
            if (cancelled.getAsBoolean()) throw new CancellationException();
            for (int x = 0; x < side; x++) {
                int cell = z * side + x;
                if (heights[cell] == Integer.MAX_VALUE) continue;
                int neighbor = Integer.MAX_VALUE;
                if (x > 0) neighbor = heights[cell - 1];
                if (x + 1 < side) neighbor = Math.min(neighbor, heights[cell + 1]);
                if (z > 0) neighbor = Math.min(neighbor, heights[cell - side]);
                if (z + 1 < side) neighbor = Math.min(neighbor, heights[cell + side]);
                if (neighbor >= heights[cell]) continue;
                int drop = heights[cell] - neighbor;
                long exposed = air[cell] & ((1L << Math.min(ReliefTile.DEPTH, drop)) - 1);
                while (exposed != 0) {
                    int offset = Long.numberOfTrailingZeros(exposed);
                    add(pending, cell, offset);
                    exposed &= exposed - 1;
                }
                if (drop > ReliefTile.DEPTH) {
                    var tile = tileAt(x, z);
                    int column = column(x, z);
                    for (int offset = ReliefTile.DEPTH; offset < Math.min(drop, tile.depth(column)); offset++) {
                        if (tile.sampledAir(column, offset)) add(pending, cell, offset);
                    }
                }
            }
        }
        int count = 0;
        // each breadth-first frontier is one more block from an exterior opening
        for (int distance = 0; distance <= CAVE_FOG_DISTANCE && !pending.isEmpty(); distance++) {
            int frontier = pending.size();
            for (int i = 0; i < frontier; i++) {
                if ((count++ & 4095) == 0 && cancelled.getAsBoolean()) throw new CancellationException();
                int entry = pending.dequeueInt(), cell = entry / depthStride, offset = entry % depthStride;
                int y = heights[cell] - offset, x = cell % side, z = cell / side;
                if (distance != 0 && y < tileAt(x, z).ground()[column(x, z)])
                    caveDistances.put(entry, (byte) distance);
                if (distance == CAVE_FOG_DISTANCE) continue;
                add(pending, cell, offset - 1);
                add(pending, cell, offset + 1);
                if (x > 0) addAt(pending, cell - 1, y);
                if (x + 1 < side) addAt(pending, cell + 1, y);
                if (z > 0) addAt(pending, cell - side, y);
                if (z + 1 < side) addAt(pending, cell + side, y);
            }
        }
    }

    int caveDistance(int x, int y, int z) {
        int cell = z * side + x;
        if (heights[cell] == Integer.MAX_VALUE) return 0;
        int offset = heights[cell] - y;
        return offset < 0 || offset >= depthStride ? 0 : caveDistances.get(cell * depthStride + offset);
    }

    int fogCorners(int x, int y, int z, int face) {
        if (!contains(x, y, z)) return 0;
        boolean vertical = face != ReliefMesh.TOP && face != ReliefMesh.BOTTOM;
        boolean xWall = face == ReliefMesh.WEST || face == ReliefMesh.EAST;
        int packed = 0;
        for (int corner = 0; corner < 4; corner++) {
            int du = (corner & 1) == 0 ? -1 : 1;
            int dv = (corner & 2) == 0 ? -1 : 1;
            int sum = 0, count = 0;
            for (int u = 0; u <= 1; u++) for (int v = 0; v <= 1; v++) {
                int px = x + (xWall ? 0 : du * u);
                int py = y + (xWall ? du * u : vertical ? dv * v : 0);
                int pz = z + (vertical && !xWall ? 0 : dv * v);
                if (px < 0 || px >= side || pz < 0 || pz >= side || !contains(px, py, pz)) continue;
                sum += caveDistance(px, py, pz);
                count++;
            }
            int opacity = Math.round(63 * fogAmount((float)sum / count));
            packed |= opacity << (corner * 6);
        }
        return packed;
    }

    static float fogAmount(float distance) {
        float depth = Math.min(1, distance / CAVE_FOG_DISTANCE);
        return depth * depth * (3 - 2 * depth);
    }

    boolean contains(int x, int y, int z) {
        int cell = z * side + x;
        if (heights[cell] == Integer.MAX_VALUE) return false;
        int offset = heights[cell] - y;
        if (offset < 0 || offset >= depthStride) return false;
        if (offset < ReliefTile.DEPTH) return (connected[cell] & (1L << offset)) != 0;
        return deepConnected.get(deepIndex(cell, offset));
    }

    private void addAt(IntArrayFIFOQueue pending, int cell, int y) {
        if (heights[cell] != Integer.MAX_VALUE) add(pending, cell, heights[cell] - y);
    }

    private void add(IntArrayFIFOQueue pending, int cell, int offset) {
        if (offset < 0 || offset >= depthStride) return;
        if (offset < ReliefTile.DEPTH) {
            long bit = 1L << offset;
            if ((air[cell] & bit) == 0 || (connected[cell] & bit) != 0) return;
            connected[cell] |= bit;
        } else {
            int index = deepIndex(cell, offset);
            if (deepConnected.get(index)) return;
            int x = cell % side, z = cell / side;
            var tile = tileAt(x, z);
            if (tile == null || !tile.sampledAir(column(x, z), offset)) return;
            deepConnected.set(index);
        }
        pending.enqueue(cell * depthStride + offset);
    }

    private int deepIndex(int cell, int offset) {
        return cell * (depthStride - ReliefTile.DEPTH) + offset - ReliefTile.DEPTH;
    }

    private ReliefTile tileAt(int x, int z) {
        return tiles[(z >> 4) * tileSide + (x >> 4)];
    }

    private static int column(int x, int z) {
        return (z & 15) * 16 + (x & 15);
    }
}
