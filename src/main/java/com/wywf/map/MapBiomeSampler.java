package com.wywf.map;

import com.wywf.search.WorldContext;
import net.minecraft.core.Holder;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.Biomes;
import java.util.*;

final class MapBiomeSampler {
    final WorldContext context;
    private final BiomeManager blocks;
    private final boolean overworld;
    private record ClimateBiome(String id, float temperature, boolean cave) {}
    private final Map<Holder<Biome>, ClimateBiome> metadata = new IdentityHashMap<>();
    private final Map<Long, Holder<Biome>> biomes = new LinkedHashMap<>(1024, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, Holder<Biome>> entry) { return size() > 65536; }
    };
    private final Map<Long, Float> climates = new LinkedHashMap<>(1024, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, Float> entry) { return size() > 32768; }
    };
    MapBiomeSampler(WorldContext context) {
        this.context = context;
        overworld = context.noiseSettingsKey().equals(net.minecraft.world.level.levelgen.NoiseGeneratorSettings.OVERWORLD);
        blocks = new BiomeManager(this::noise, BiomeManager.obfuscateSeed(context.seed));
    }
    private Holder<Biome> noise(int x, int y, int z) {
        return biomes.computeIfAbsent(BlockPos.asLong(x, y, z), key -> context.noiseBiomeAt(x, y, z));
    }
    private Holder<Biome> biome(int x, int y, int z, boolean fine) {
        return fine ? blocks.getBiome(new BlockPos(x,y,z)) : noise(x >> 2,y >> 2,z >> 2);
    }
    private ClimateBiome metadata(Holder<Biome> biome) {
        return metadata.computeIfAbsent(biome, holder -> {
            String id = holder.unwrapKey().orElseThrow().identifier().toString();
            return new ClimateBiome(id, holder.value().getBaseTemperature(), BiomeMapColors.cave(id));
        });
    }
    BiomeMapSnapshot.Cell point(int x, int y, int z, boolean fine) {
        var sampled = biome(x, y, z, fine);
        if (sampled == null) throw new IllegalStateException("Missing biome");
        var current = metadata(sampled);
        var upper = current;
        if (overworld && (y < 64 || current.cave())) {
            int reference = 128;
            upper = metadata(biome(x, reference, z, fine));
            while (upper.cave() && reference < 384) upper = metadata(biome(x, reference += 64, z, fine));
            if (y >= 64 && current.cave()) current = upper;
        }
        return new BiomeMapSnapshot.Cell(current.id(), current.temperature(), upper.id(), upper.temperature());
    }
    int riverAtQuart(int x, int y, int z) {
        var sample = noise(x, y, z);
        if (sample.is(Biomes.RIVER)) return RiverLinks.RIVER;
        return sample.is(Biomes.FROZEN_RIVER) ? RiverLinks.FROZEN_RIVER : 0;
    }

    float climate(int x, int y, int z) {
        return climates.computeIfAbsent(BlockPos.asLong(x >> 2,y >> 2,z >> 2), key ->
                net.minecraft.world.level.biome.Climate.unquantizeCoord(context.sampler().sample(x >> 2,y >> 2,z >> 2).temperature()));
    }
}
