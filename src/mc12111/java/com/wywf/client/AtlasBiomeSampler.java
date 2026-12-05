package com.wywf.client;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;

final class AtlasBiomeSampler {
    private final BiomeManager manager;
    private final BiomeManager.NoiseBiomeSource local;
    private boolean provisional;

    AtlasBiomeSampler(BiomeManager manager, BiomeManager.NoiseBiomeSource available, BiomeManager.NoiseBiomeSource local) {
        this.manager = manager.withDifferentSource(available);
        this.local = local;
    }

    Holder<Biome> at(BlockPos pos) {
        var biome = manager.getBiome(pos);
        if (biome != null) return biome;
        provisional = true;
        return local.getNoiseBiome(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2);
    }

    boolean provisional() {
        return provisional;
    }
}
