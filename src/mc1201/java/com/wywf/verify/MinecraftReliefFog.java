package com.wywf.verify;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;


public final class MinecraftReliefFog {
    public static int at(Level level, BlockPos pos) {
        return 0xFF000000 | level.getBiome(pos).value().getFogColor();
    }

    public static int biome(Biome biome) {
        return 0xFF000000 | biome.getFogColor();
    }

    private MinecraftReliefFog() {}
}
