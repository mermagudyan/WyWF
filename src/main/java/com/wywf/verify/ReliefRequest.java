package com.wywf.verify;

import com.wywf.core.DimensionSpace;
import net.minecraft.core.BlockPos;

public record ReliefRequest(DimensionSpace dimension, int x, int z, Integer cut, BlockPos focus) {
    record TileOrigin(int x, int z) {}

    java.util.List<TileOrigin> missingByDistance(java.util.Set<Long> known) {
        var chunks = new java.util.ArrayList<TileOrigin>();
        for (int dz = 0; dz < ReliefBlocks.SIZE; dz += 16) {
            for (int dx = 0; dx < ReliefBlocks.SIZE; dx += 16) {
                int tileX = x + dx, tileZ = z + dz;
                if (!known.contains(SurfaceCache.key(tileX, tileZ))) chunks.add(new TileOrigin(tileX, tileZ));
            }
        }
        chunks.sort(java.util.Comparator.comparingLong(tile -> {
            long dx = (long)tile.x() + 8 - focus.getX(), dz = (long)tile.z() + 8 - focus.getZ();
            return dx * dx + dz * dz;
        }));
        return chunks;
    }

    public boolean containsFocus(int chunkX, int chunkZ) {
        return (focus.getX() >> 4) == (chunkX >> 4) && (focus.getZ() >> 4) == (chunkZ >> 4);
    }
}
