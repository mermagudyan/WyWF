package com.wywf.search;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public final class WorldContext {

    public final long seed;
    public final BiomeSource biomeSource;
    public final SpawnBlockPredictor spawnPredictor;

    private final HolderLookup.Provider registries;
    private final ResourceKey<NoiseGeneratorSettings> noiseSettingsKey;
    private final NoiseGeneratorSettings noiseSettings;
    private final HolderLookup.RegistryLookup<StructureSet> structureSets;

    public final Map<ResourceKey<Structure>, List<StructurePlacement>> placementsByStructure;

    private final Supplier<Climate.Sampler> samplerSupplier;
    private final Supplier<ReusableTerrainSampler> terrainSamplerSupplier;
    private final Supplier<RandomState> randomStateSupplier;

    private Climate.Sampler resolverSampler;
    private BiomeResolver resolver;

    private final int terrainMinY;
    private final int terrainMaxY;

    public WorldContext(long seed,
                        BiomeSource biomeSource,
                        Supplier<Climate.Sampler> samplerSupplier,
                        Map<ResourceKey<Structure>, List<StructurePlacement>> placementsByStructure,
                        SpawnBlockPredictor spawnPredictor,
                        HolderLookup.Provider registries,
                        ResourceKey<NoiseGeneratorSettings> noiseSettingsKey,
                        HolderLookup.RegistryLookup<StructureSet> structureSets,
                        NoiseGeneratorSettings noiseSettings,
                        Supplier<ReusableTerrainSampler> terrainSamplerSupplier,
                        Supplier<RandomState> randomStateSupplier) {
        this.seed = seed;
        this.biomeSource = biomeSource;
        this.samplerSupplier = samplerSupplier;
        this.placementsByStructure = placementsByStructure;
        this.spawnPredictor = spawnPredictor;
        this.registries = registries;
        this.noiseSettingsKey = noiseSettingsKey;
        this.structureSets = structureSets;
        this.noiseSettings = noiseSettings;
        this.terrainSamplerSupplier = terrainSamplerSupplier;
        this.randomStateSupplier = randomStateSupplier;
        NoiseSettings ns = noiseSettings != null ? noiseSettings.noiseSettings() : null;
        this.terrainMinY = ns != null ? ns.minY() : -64;
        this.terrainMaxY = ns != null ? ns.minY() + ns.height() : 320;
    }

    public Climate.Sampler sampler() {
        return samplerSupplier != null ? samplerSupplier.get() : null;
    }

    public RandomState randomState() {
        return randomStateSupplier != null ? randomStateSupplier.get() : null;
    }

    // Biome lookup on the 26.3 resolver API, resolver cached per sampler
    private net.minecraft.world.level.biome.BiomeManager blockBiomes;
    public Holder<Biome> blockBiomeAt(int x, int y, int z) {
        if (blockBiomes == null) blockBiomes = new net.minecraft.world.level.biome.BiomeManager(this::noiseBiomeAt,
                net.minecraft.world.level.biome.BiomeManager.obfuscateSeed(seed));
        return blockBiomes.getBiome(new net.minecraft.core.BlockPos(x, y, z));
    }

    public Holder<Biome> noiseBiomeAt(int quartX, int quartY, int quartZ) {
        Climate.Sampler s = sampler();
        if (biomeSource == null || s == null) return null;
        if (resolver == null || resolverSampler != s) {
            resolver = biomeSource.createResolver(s);
            resolverSampler = s;
        }
        return resolver.getNoiseBiome(quartX, quartY, quartZ);
    }

    public List<StructurePlacement> placementsFor(ResourceKey<Structure> key) {
        return placementsByStructure.getOrDefault(key, List.of());
    }

    public HolderLookup.Provider registries() { return registries; }

    public ResourceKey<NoiseGeneratorSettings> noiseSettingsKey() { return noiseSettingsKey; }

    public HolderLookup.RegistryLookup<StructureSet> structureSets() { return structureSets; }

    public NoiseGeneratorSettings noiseSettings() { return noiseSettings; }

    // Map nodes use vanilla base terrain before surface features
    private net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator mapGenerator;
    public int mapHeight(int x, int z) {
        if (mapGenerator == null) mapGenerator = new net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator(biomeSource,
                registries.lookupOrThrow(net.minecraft.core.registries.Registries.NOISE_SETTINGS).getOrThrow(noiseSettingsKey));
        var bounds = net.minecraft.world.level.LevelHeightAccessor.create(terrainMinY, terrainMaxY - terrainMinY);
        if (noiseSettingsKey.equals(NoiseGeneratorSettings.END)) {
            int firstFree = mapGenerator.getBaseHeight(x, z,
                    net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, bounds, randomState());
            return firstFree == terrainMinY ? Integer.MIN_VALUE : firstFree - 1;
        }
        var floor = net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG;
        var solid = noiseSettings.defaultBlock();
        var fluid = noiseSettings.defaultFluid();
        if (floor.isOpaque().test(solid) && solid.getFluidState().isEmpty() && !floor.isOpaque().test(fluid)
                && (fluid.isAir() || !fluid.getFluidState().isEmpty())) {
            // vanilla's ocean floor predicate can stop at the first solid block
            int firstFree = mapGenerator.getBaseHeight(x, z,
                    floor, bounds, randomState());
            return Math.max(terrainMinY, firstFree - 1);
        }
        var column = mapGenerator.getBaseColumn(x, z, bounds, randomState());
        for (int y = terrainMaxY - 1; y >= terrainMinY; y--) {
            var state = column.getBlock(y);
            if (!state.isAir() && state.getFluidState().isEmpty()) return y;
        }
        return terrainMinY;
    }
    // Height of the top solid block via final density
    public int computeHeight(int blockX, int blockZ) {
        ReusableTerrainSampler sampler = terrainSamplerSupplier != null
                ? terrainSamplerSupplier.get() : null;
        if (sampler == null) {
            // Fail visibly instead of masking init errors with a fake height
            throw new IllegalStateException("Terrain sampler not initialized for seed " + seed);
        }
        return sampler.computeHeight(blockX, blockZ);
    }

    // Flat enough for structures: 5-point height spread within maxDelta
    public boolean isTerrainFlatEnough(int blockX, int blockZ, int maxDelta) {
        int h0 = computeHeight(blockX, blockZ);
        int h1 = computeHeight(blockX + 4, blockZ);
        int h2 = computeHeight(blockX, blockZ + 4);
        int h3 = computeHeight(blockX - 4, blockZ);
        int h4 = computeHeight(blockX, blockZ - 4);
        int min = Math.min(h0, Math.min(h1, Math.min(h2, Math.min(h3, h4))));
        int max = Math.max(h0, Math.max(h1, Math.max(h2, Math.max(h3, h4))));
        return (max - min) <= maxDelta;
    }

    // Above sea level at (blockX, blockZ)
    public boolean isAboveSeaLevel(int blockX, int blockZ) {
        return computeHeight(blockX, blockZ) > noiseSettings.seaLevel();
    }
}
