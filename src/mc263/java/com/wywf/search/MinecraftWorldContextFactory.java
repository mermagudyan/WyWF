package com.wywf.search;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.core.HolderGetter;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class MinecraftWorldContextFactory implements WorldContextFactory {

    private volatile HolderLookup.Provider registries;
    private volatile BiomeSource biomeSource;
    private volatile HolderLookup.RegistryLookup<StructureSet> structureSets;
    private volatile HolderLookup.RegistryLookup<Structure> structures;
    private volatile Map<ResourceKey<Structure>, List<StructurePlacement>> placementsByStructure;
    private volatile Holder<NoiseGeneratorSettings> noiseSettingsHolder;
    private volatile NoiseGeneratorSettings noiseSettings;
    private volatile HolderGetter<NormalNoise> noiseParameters;
    private volatile SpawnBlockPredictor spawnPredictor;

    private final ThreadLocal<ReusableClimateSampler> reusableSampler =
            ThreadLocal.withInitial(() -> new ReusableClimateSampler(noiseSettings, noiseParameters));

    private final ThreadLocal<ReusableTerrainSampler> reusableTerrainSampler =
            ThreadLocal.withInitial(() -> new ReusableTerrainSampler(noiseSettings, noiseParameters));

    private void ensureInit() {
        if (registries == null) initialize();
    }

    private synchronized void initialize() {
        if (registries != null) return;

        HolderLookup.Provider r = VanillaRegistries.createWorldLookup();

        HolderLookup.RegistryLookup<MultiNoiseBiomeSourceParameterList> presets =
                r.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST);
        Holder<MultiNoiseBiomeSourceParameterList> overworldPreset =
                presets.getOrThrow(MultiNoiseBiomeSourceParameterLists.OVERWORLD);

        this.biomeSource    = MultiNoiseBiomeSource.createFromPreset(overworldPreset);
        this.structureSets  = r.lookupOrThrow(Registries.STRUCTURE_SET);
        this.structures     = r.lookupOrThrow(Registries.STRUCTURE);

        this.placementsByStructure = buildPlacements(this.structureSets);

        this.noiseSettingsHolder = r.lookupOrThrow(Registries.NOISE_SETTINGS)
                .getOrThrow(NoiseGeneratorSettings.OVERWORLD);
        this.noiseSettings    = this.noiseSettingsHolder.value();
        this.noiseParameters  = r.lookupOrThrow(Registries.NOISE);

        this.spawnPredictor = new SpawnBlockPredictor();

        this.registries     = r;
    }

    private HolderLookup.RegistryLookup<StructureSet> structureSets() {
        return structureSets;
    }

    private static Map<ResourceKey<Structure>, List<StructurePlacement>> buildPlacements(
            HolderLookup.RegistryLookup<StructureSet> sets) {
        Map<ResourceKey<Structure>, List<StructurePlacement>> map = new HashMap<>();
        sets.listElements().forEach(ref -> {
            StructureSet set = ref.value();
            StructurePlacement placement = set.placement();
            for (StructureSet.StructureSelectionEntry entry : set.structures()) {
                entry.structure().unwrapKey().ifPresent(key ->
                        map.computeIfAbsent(key, k -> new ArrayList<>()).add(placement));
            }
        });
        return Map.copyOf(map);
    }

    @Override
    public WorldContext create(long seed, boolean accurateRings) {
        ensureInit();
        return new WorldContext(seed, biomeSource, () -> samplerFor(seed),
                placementsByStructure, spawnPredictor,
                registries, NoiseGeneratorSettings.OVERWORLD, structureSets,
                noiseSettings, () -> terrainSamplerFor(seed), () -> randomStateFor(seed));
    }

    public WorldContext createDimension(long seed, com.wywf.core.DimensionSpace dimension) {
        if (dimension == com.wywf.core.DimensionSpace.OVERWORLD) return create(seed, false);
        ensureInit();
        var key = dimension == com.wywf.core.DimensionSpace.NETHER ? NoiseGeneratorSettings.NETHER : NoiseGeneratorSettings.END;
        var holder = registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(key);
        BiomeSource source = dimension == com.wywf.core.DimensionSpace.NETHER
                ? MultiNoiseBiomeSource.createFromPreset(registries.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
                        .getOrThrow(MultiNoiseBiomeSourceParameterLists.NETHER))
                : net.minecraft.world.level.biome.TheEndBiomeSource.create(registries.lookupOrThrow(Registries.BIOME));
        var state = RandomState.createForTesting(noiseParameters, seed, holder.value());
        var sampler = state.createClimateSampler(net.minecraft.world.level.levelgen.densityfunction.SamplerContext.builder().enableCaches().build());
        var terrain = new ReusableTerrainSampler(holder.value(), noiseParameters);
        terrain.reseed(seed);
        return new WorldContext(seed, source, () -> sampler, placementsByStructure, spawnPredictor, registries,
                key, structureSets, holder.value(), () -> terrain, () -> state);
    }

    private ReusableTerrainSampler terrainSamplerFor(long seed) {
        ensureInit();
        ReusableTerrainSampler s = reusableTerrainSampler.get();
        s.reseed(seed);
        return s;
    }

    @Override
    public Climate.Sampler samplerFor(long seed) {
        ensureInit();
        ReusableClimateSampler s = reusableSampler.get();
        s.reseed(seed);
        return s.sampler();
    }

    private RandomState randomStateFor(long seed) {
        ensureInit();
        ReusableClimateSampler s = reusableSampler.get();
        s.reseed(seed);
        return s.state();
    }

    @Override
    public boolean isStructureAvailable(String structureId) {
        ensureInit();
        Identifier id = Identifier.tryParse(structureId);
        if (id == null) return false;
        return structures.get(ResourceKey.create(Registries.STRUCTURE, id)).isPresent();
    }

    @Override
    public boolean isStructureSetAvailable(String structureSetId) {
        ensureInit();
        Identifier id = Identifier.tryParse(structureSetId);
        if (id == null) return false;
        return structureSets.get(ResourceKey.create(Registries.STRUCTURE_SET, id)).isPresent();
    }

    @Override
    public boolean isBiomeAvailable(String biomeId) {
        ensureInit();
        Identifier id = Identifier.tryParse(biomeId);
        if (id == null) return false;
        return registries.lookupOrThrow(Registries.BIOME)
                .get(ResourceKey.create(Registries.BIOME, id)).isPresent();
    }
}
