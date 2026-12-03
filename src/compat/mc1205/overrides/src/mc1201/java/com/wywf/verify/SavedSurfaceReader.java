package com.wywf.verify;

import dev.diylib.math.DiyMath;

import com.mojang.serialization.Codec;
import com.wywf.core.DimensionSpace;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.core.IdMapper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.chunk.PalettedContainer.Strategy;
import net.minecraft.world.level.chunk.storage.RegionFileVersion;
import net.minecraft.world.level.material.MapColor;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public final class SavedSurfaceReader {
    private static List<CompoundTag> compounds(CompoundTag tag, String key) {
        var tags = tag.getList(key, net.minecraft.nbt.Tag.TAG_COMPOUND);
        List<CompoundTag> result = new ArrayList<>(tags.size());
        for (int i = 0; i < tags.size(); i++) result.add(tags.getCompound(i));
        return result;
    }

    private static final String DEFAULT_BIOME = "minecraft:plains";
    private static final int SECTOR_BYTES = 4096;
    private static final Codec<PalettedContainer<BlockState>> BLOCKS = PalettedContainer.codecRW(
            Block.BLOCK_STATE_REGISTRY, BlockState.CODEC, Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState());
    private static final Codec<PalettedContainerRO<String>> BIOMES = PalettedContainer.codecRO(
            new IdMapper<>(), Codec.STRING, Strategy.SECTION_BIOMES, DEFAULT_BIOME);
    private final Path directory;
    private final DimensionSpace dimension;
    private final HolderGetter<Biome> biomeRegistry;

    public static boolean supportsRegionFiles() { return true; }
    private final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<Optional<Chunk>> chunks =
            new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
    private record Section(PalettedContainer<BlockState> blocks, PalettedContainerRO<String> biomes) {}
    private record Chunk(int minSection, SimpleBitStorage heights, Section[] sections) {
        int maxY() { return (minSection + (minSection == -4 ? 24 : 16)) * 16 - 1; }

        Section section(int y) {
            int index = y - minSection;
            return index < 0 || index >= sections.length ? null : sections[index];
        }

        BlockState at(int x, int y, int z) {
            var section = section(y >> 4);
            return section == null ? Blocks.AIR.defaultBlockState() : section.blocks.get(x & 15, y & 15, z & 15);
        }
    }

    private SavedSurfaceReader(Path world, DimensionSpace dimension, HolderGetter<Biome> biomeRegistry) {
        this.dimension = dimension;
        this.biomeRegistry = biomeRegistry;
        var key = switch (dimension) {
            case OVERWORLD -> Level.OVERWORLD;
            case NETHER -> Level.NETHER;
            case END -> Level.END;
        };
        directory = DimensionType.getStorageFolder(key, world).resolve("region");
    }

    public static Map<Long, SurfaceSnapshot> readVisited(Path world, long seed, DimensionSpace dimension, List<Long> keys,
                                                         HolderGetter<Biome> biomes) {
        if (biomes == null && hasDatapacks(world)) return Map.of();
        var reader = new SavedSurfaceReader(world, dimension, biomes);
        var result = new HashMap<Long, SurfaceSnapshot>();
        for (long key : keys) {
            var tile = reader.tile(seed, (int)(key >> 32) << 4, (int)key << 4);
            if (tile != null) result.put(key, tile);
        }
        return result;
    }

    public static List<SurfaceSnapshot> read(Path world, long seed, DimensionSpace dimension, int x, int z,
                                             HolderGetter<Biome> biomes) {
        if (biomes == null && hasDatapacks(world)) return List.of();
        var reader = new SavedSurfaceReader(world, dimension, biomes);
        var result = new ArrayList<SurfaceSnapshot>();
        int startX = (x - 32) & ~15, startZ = (z - 32) & ~15;
        for (int dz = 0; dz < 64 && !Thread.currentThread().isInterrupted(); dz += 16)
            for (int dx = 0; dx < 64; dx += 16) {
                var tile = reader.tile(seed, startX + dx, startZ + dz);
                if (tile != null) result.add(tile);
            }
        return result;
    }

    public static List<ReliefTile> reliefPage(Path world, long seed, ReliefRequest request, HolderGetter<Biome> biomes) {
        return reliefPage(world, seed, request, biomes, java.util.Set.of());
    }

    public static List<ReliefTile> reliefPage(Path world, long seed, ReliefRequest request, HolderGetter<Biome> biomes,
                                            java.util.Set<Long> alreadyShown) {
        if (biomes == null && hasDatapacks(world)) return List.of();
        var reader = new SavedSurfaceReader(world, request.dimension(), biomes);
        var result = new ArrayList<ReliefTile>();
        var manager = new BiomeManager(reader::noiseBiome, BiomeManager.obfuscateSeed(seed));
        for (var tileOrigin : request.missingByDistance(alreadyShown)) {
            int x = tileOrigin.x(), z = tileOrigin.z();
            var chunk = reader.chunk(x >> 4, z >> 4);
            if (chunk != null) {
                int bottom = chunk.minSection * 16;
                int fog = request.dimension() == DimensionSpace.NETHER && request.containsFocus(x, z)
                        ? reader.fogAt(seed, request.focus()) : 0;
                var tintView = reader.tintView(manager, chunk);
                result.add(ReliefBlocks.tile(request.dimension(), x, z, request.cut(), bottom, chunk.maxY(), tintView,
                        p -> chunk.at(p.getX(), p.getY(), p.getZ()),
                        (wx, wz) -> bottom + chunk.heights.get((wz & 15) * 16 + (wx & 15)) - 1,
                        (wx, wz) -> reader.reliefHeight(wx, wz, x, z, chunk),
                        p -> reader.riverAt(manager, p), p -> reader.waterTint(manager, p),
                        p -> reader.customBiomeAt(manager, p), fog));
            }
        }
        return result;
    }

    private int reliefHeight(int wx, int wz, int x, int z, Chunk current) {
        var neighbor = wx >> 4 == x >> 4 && wz >> 4 == z >> 4 ? current : chunk(wx >> 4, wz >> 4);
        return neighbor == null ? Integer.MIN_VALUE
                : neighbor.minSection * 16 + neighbor.heights.get((wz & 15) * 16 + (wx & 15)) - 1;
    }

    private int waterTint(BiomeManager manager, BlockPos pos) {
        try {
            return manager.getBiome(pos).unwrapKey()
                    .map(key -> com.wywf.map.WaterMap.tint(key.location().toString())).orElse(0xFF1B464E);
        } catch (MissingBiome unavailable) {
            var chunk = chunk(pos.getX() >> 4, pos.getZ() >> 4);
            var section = chunk == null ? null : chunk.section(pos.getY() >> 4);
            if (section == null) return 0xFF1B464E;
            return com.wywf.map.WaterMap.tint(section.biomes.get(pos.getX() >> 2 & 3, pos.getY() >> 2 & 3, pos.getZ() >> 2 & 3));
        }
    }

    private boolean riverAt(BiomeManager manager, BlockPos pos) {
        try {
            var biome = manager.getBiome(pos);
            return biome.is(Biomes.RIVER) || biome.is(Biomes.FROZEN_RIVER);
        } catch (MissingBiome unavailable) {
            var chunk = chunk(pos.getX() >> 4, pos.getZ() >> 4);
            var section = chunk == null ? null : chunk.section(pos.getY() >> 4);
            if (section == null) return false;
            var id = section.biomes.get(pos.getX() >> 2 & 3, pos.getY() >> 2 & 3, pos.getZ() >> 2 & 3);
            return id.equals("minecraft:river") || id.equals("minecraft:frozen_river");
        }
    }

    private int fogAt(long seed, BlockPos focus) {
        var manager = new BiomeManager(this::noiseBiome, BiomeManager.obfuscateSeed(seed));
        try {
            return MinecraftReliefFog.biome(manager.getBiome(focus).value());
        } catch (MissingBiome unavailable) {
            try {
                return MinecraftReliefFog.biome(noiseBiome(focus.getX() >> 2, focus.getY() >> 2, focus.getZ() >> 2).value());
            } catch (MissingBiome missing) {
                return 0;
            }
        }
    }

    private static boolean hasDatapacks(Path world) {
        Path packs = world.resolve("datapacks");
        if (!Files.isDirectory(packs)) return false;
        try (var entries = Files.list(packs)) {
            return entries.findAny().isPresent();
        } catch (IOException unavailable) {
            return true;
        }
    }

    private Chunk chunk(int x, int z) {
        return chunks.computeIfAbsent(SurfaceCache.key(x << 4, z << 4), key -> {
            try {
                return Optional.ofNullable(decode(readChunk(x, z)));
            } catch (IOException | IllegalArgumentException unreadable) {
                return Optional.empty();
            }
        }).orElse(null);
    }

    public record GatewayPage(List<MapFeature> features, java.util.Set<Long> savedChunks, boolean incomplete) {}

    public static GatewayPage endReturnGateways(Path world, int x, int z) {
        var reader = new SavedSurfaceReader(world, DimensionSpace.END, null);
        var features = new ArrayList<MapFeature>();
        var saved = new java.util.HashSet<Long>();
        boolean incomplete = false;
        for (int cz = z >> 4; cz < (z >> 4) + 4; cz++) for (int cx = x >> 4; cx < (x >> 4) + 4; cx++) {
            if (!EndReturnGateways.mayContain(cx, cz)) continue;
            try {
                var chunk = reader.readChunk(cx, cz);
                if (chunk == null) {
                    incomplete = true;
                    continue;
                }
                saved.add(SurfaceCache.key(cx << 4, cz << 4));
                for (var entity : compounds(chunk, "block_entities")) {
                    if (!entity.getString("id").equals("minecraft:end_gateway")) continue;
                    var source = new BlockPos(entity.getInt("x"), entity.getInt("y"), entity.getInt("z"));
                    if ((source.getX() >> 4) == cx && (source.getZ() >> 4) == cz)
                        EndReturnGateways.fromGateway(source, entity).ifPresent(features::add);
                }
            } catch (IOException | IllegalArgumentException error) {
                incomplete = true;
                com.wywf.WYWFClient.LOGGER.debug("Could not read saved End gateways at {}, {}", cx, cz, error);
            }
        }
        return new GatewayPage(List.copyOf(features), java.util.Set.copyOf(saved), incomplete);
    }

    private CompoundTag readChunk(int x, int z) throws IOException {
        Path region = directory.resolve("r." + (x >> 5) + "." + (z >> 5) + ".mca");
        if (!Files.isRegularFile(region)) return null;
        try (var file = FileChannel.open(region)) {
            ByteBuffer header = ByteBuffer.allocate(4);
            if (!readFully(file, header, 4L * ((x & 31) + (z & 31) * 32))) return null;
            int entry = header.getInt(0), offset = entry >>> 8, sectors = entry & 255;
            if (offset < 2 || sectors == 0) return null;
            long start = (long) offset * SECTOR_BYTES;
            ByteBuffer chunkHeader = ByteBuffer.allocate(5);
            if (!readFully(file, chunkHeader, start)) return null;
            int length = chunkHeader.getInt(0) - 1;
            int format = chunkHeader.get(4) & 255;
            if (length < 1 || length > sectors * SECTOR_BYTES - 5 || (format & 128) != 0) return null;
            var compression = RegionFileVersion.fromId(format);
            if (compression == null || compression == RegionFileVersion.VERSION_CUSTOM) return null;
            ByteBuffer payload = ByteBuffer.allocate(length);
            if (!readFully(file, payload, start + 5)) return null;
            try (var input = new DataInputStream(compression.wrap(new ByteArrayInputStream(payload.array())))) {
                var root = NbtIo.read(input, NbtAccounter.create(16L * 1024 * 1024));
                if (root.getInt("DataVersion") != SharedConstants.getCurrentVersion().getDataVersion().getVersion()
                        || root.getInt("xPos") != x || root.getInt("zPos") != z
                        || !root.getString("Status").equals("minecraft:full")) return null;
                return root;
            }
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

    private static Chunk decode(CompoundTag root) {
        if (root == null) return null;
        int minSection = (root.contains("yPos", 99) ? root.getInt("yPos") : Integer.MIN_VALUE);
        if (minSection != -4 && minSection != 0) return null;
        int sectionCount = minSection == -4 ? 24 : 16;
        var packed = root.getCompound("Heightmaps").getLongArray("WORLD_SURFACE");
        if (packed == null) return null;
        var sections = new Section[sectionCount];
        for (var section : compounds(root, "sections")) {
            int y = section.contains("Y", net.minecraft.nbt.Tag.TAG_ANY_NUMERIC) ? section.getByte("Y") : -128;
            if (y < minSection || y >= minSection + sectionCount) continue;
            var blocks = BLOCKS.parse(NbtOps.INSTANCE, section.getCompound("block_states")).result();
            var biomes = BIOMES.parse(NbtOps.INSTANCE, section.getCompound("biomes")).result();
            if (blocks.isEmpty() || biomes.isEmpty()) return null;
            sections[y - minSection] = new Section(blocks.orElseThrow(), biomes.orElseThrow());
        }
        return new Chunk(minSection, new SimpleBitStorage(9, 256, packed), sections);
    }

    private static final class SavedBiomeLookup {
        static final net.minecraft.core.HolderLookup.RegistryLookup<net.minecraft.world.level.biome.Biome> LOOKUP =
                VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME);
    }
    private net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> noiseBiome(int x, int y, int z) {
        var chunk = chunk(x >> 2, z >> 2);
        if (chunk == null) throw new MissingBiome();
        var section = chunk.section(DiyMath.clamp(y >> 2, chunk.minSection, chunk.minSection + 23));
        if (section == null) throw new MissingBiome();
        var id = ResourceLocation.tryParse(section.biomes.get(x & 3, y & 3, z & 3));
        if (id == null) throw new MissingBiome();
        var registry = biomeRegistry == null ? SavedBiomeLookup.LOOKUP : biomeRegistry;
        return registry.get(ResourceKey.create(Registries.BIOME, id)).orElseThrow(MissingBiome::new);
    }
    private static final class MissingBiome extends RuntimeException {
        MissingBiome() { super(null, null, false, false); }
    }

    private Holder<Biome> biomeAt(BiomeManager manager, BlockPos pos) {
        try {
            return manager.getBiome(pos);
        } catch (MissingBiome unavailable) {
            return noiseBiome(pos.getX() >> 2, pos.getY() >> 2, pos.getZ() >> 2);
        }
    }

    private boolean customBiomeAt(BiomeManager manager, BlockPos pos) {
        try {
            return biomeAt(manager, pos).unwrapKey()
                    .map(key -> !key.location().getNamespace().equals("minecraft")).orElse(false);
        } catch (MissingBiome unavailable) {
            return false;
        }
    }

    private BlockAndTintGetter tintView(BiomeManager manager, Chunk reference) {
        return new BlockAndTintGetter() {
            @Override public int getBlockTint(BlockPos pos, ColorResolver resolver) {
                try {
                    return resolver.getColor(biomeAt(manager, pos).value(), pos.getX(), pos.getZ());
                } catch (MissingBiome unavailable) {
                    return -1;
                }
            }
            @Override public float getShade(Direction direction, boolean shade) { return 1.0f; }
            @Override public net.minecraft.world.level.lighting.LevelLightEngine getLightEngine() {
                return new net.minecraft.world.level.lighting.LevelLightEngine(null, false, false);
            }
            @Override public int getHeight() { return reference.maxY() - getMinBuildHeight() + 1; }
            @Override public int getMinBuildHeight() { return reference.minSection * 16; }
            @Override public BlockState getBlockState(BlockPos pos) {
                var local = chunk(pos.getX() >> 4, pos.getZ() >> 4);
                return local == null ? Blocks.AIR.defaultBlockState() : local.at(pos.getX(), pos.getY(), pos.getZ());
            }
            @Override public net.minecraft.world.level.material.FluidState getFluidState(BlockPos pos) {
                return getBlockState(pos).getFluidState();
            }
            @Override public net.minecraft.world.level.block.entity.BlockEntity getBlockEntity(BlockPos pos) { return null; }
        };
    }

    private SurfaceSnapshot tile(long seed, int x, int z) {
        var chunk = chunk(x >> 4, z >> 4);
        if (chunk == null) return null;
        var manager = new BiomeManager(this::noiseBiome, BiomeManager.obfuscateSeed(seed));
        int[] colors = new int[256], heights = new int[256];
        String[] blocks = new String[256], biomes = new String[256];
        float[] temperatures = new float[256], climate = new float[256];
        Arrays.fill(climate, Float.NaN);
        var biomeColors = new HashMap<String, Integer>();
        var tintView = tintView(manager, chunk);
        var pos = new BlockPos.MutableBlockPos();
        try {
            for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++) {
                int index = dz * 16 + dx;
                int wx = x + dx, wz = z + dz, bottom = chunk.minSection * 16;
                int y = DiyMath.clamp(bottom + chunk.heights.get(index) - 1, bottom, bottom + 383);
                var state = chunk.at(wx, y, wz);
                var color = state.getMapColor(EmptyBlockGetter.INSTANCE, pos.set(wx, y, wz));
                while (y > bottom && (state.isAir() || color == MapColor.NONE)) {
                    state = chunk.at(wx, --y, wz);
                    color = state.getMapColor(EmptyBlockGetter.INSTANCE, pos.set(wx, y, wz));
                }
                var biome = biomeAt(manager, pos);
                colors[index] = ReliefBlocks.surfaceColor(state, tintView, pos, bottom,
                        p -> chunk.at(p.getX(), p.getY(), p.getZ()));
                heights[index] = dimension == DimensionSpace.END && state.isAir() ? Integer.MIN_VALUE : y;
                blocks[index] = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                biomes[index] = biome.unwrapKey().orElseThrow().location().toString();
                dev.diylib.client.render.DiyBlockColors.recordBiomeColor(biomeColors, biomes[index], biome.value());
                temperatures[index] = biome.value().getBaseTemperature();
            }
        } catch (MissingBiome unavailable) {
            return null;
        }
        return new SurfaceSnapshot(seed, x, z, 16, colors, heights, blocks, biomes, temperatures, climate, true, biomeColors);
    }
}
