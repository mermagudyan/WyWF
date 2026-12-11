package com.wywf.client;

import com.wywf.WYWFClient;
import com.wywf.core.DimensionSpace;
import com.wywf.verify.SavedSurfaceReader;
import com.wywf.verify.SurfaceCache;
import com.wywf.verify.SurfaceSnapshot;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

public final class PlayerAtlas {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(
            task -> Thread.ofPlatform().daemon().name("WyWF-Atlas").unstarted(task));
    private static final Map<String, PlayerAtlas> DIMENSIONS = new HashMap<>();
    private static Object connection;
    private ClientLevel level;
    private final Path directory, index;
    private final DimensionSpace dimension;
    private final long seed;
    private final Set<Long> loaded = new HashSet<>(), legacyWalked = new HashSet<>();
    private final Map<Long, BitSet> walked = new HashMap<>();
    private final Set<Long> absent = new java.util.HashSet<>();
    private final Set<Long> provisionalBiomes = new HashSet<>(), refreshBiomes = new HashSet<>();
    private final Set<Long> dirtySurface = new HashSet<>();
    private final SurfaceCache tiles = new SurfaceCache(2048);
    private SurfaceTiles topImages;
    private MapTiles biomeImages;
    private final List<AtlasHistory.Entry> pendingWrites = new ArrayList<>();
    private boolean reading;
    private long revision, lastWrite;

    private PlayerAtlas(ClientLevel level, DimensionSpace dimension, Path directory, long seed) {
        this.level = level;
        this.dimension = dimension;
        this.directory = directory;
        this.seed = seed;
        index = directory == null || dimension == null ? null : AtlasHistory.index(directory);
        if (index != null) IO.execute(() -> readIndex(Minecraft.getInstance()));
    }

    public static PlayerAtlas current(Minecraft client) {
        if (client.getConnection() != connection) {
            disconnect();
            connection = client.getConnection();
        }
        if (client.level == null || client.player == null || connection == null) return null;
        var local = client.getSingleplayerServer();
        String key = client.level.dimension().identifier().toString();
        var dimension = Arrays.stream(DimensionSpace.values()).filter(candidate -> candidate.id.equals(key)).findFirst().orElse(null);
        var atlas = DIMENSIONS.computeIfAbsent(key, id -> new PlayerAtlas(client.level, dimension,
                local == null ? null : local.getWorldPath(LevelResource.ROOT),
                local == null ? 0 : local.overworld().getSeed()));
        atlas.level = client.level;
        return atlas;
    }

    public static void chunkLoaded(ClientLevel level, net.minecraft.world.level.chunk.LevelChunk chunk) {
        var client = Minecraft.getInstance();
        if (client.level != level || client.player == null || client.player.isSpectator()) return;
        var atlas = current(client);
        var pos = chunk.getPos();
        if (atlas != null) {
            atlas.invalidateSurface(pos.x() << 4, pos.z() << 4);
            atlas.recordLoaded(SurfaceCache.key(pos.x() << 4, pos.z() << 4));
            atlas.biomeNeighborArrived(pos.x(), pos.z());
        }
    }

    public static void blockChanged(ClientLevel level, BlockPos pos) {
        var client = Minecraft.getInstance();
        if (client.level != level || client.getConnection() != connection) return;
        var atlas = DIMENSIONS.get(level.dimension().identifier().toString());
        if (atlas != null && atlas.level == level) atlas.invalidateSurface(pos.getX(), pos.getZ());
    }

    private void invalidateSurface(int x, int z) {
        if (tiles.get(x, z) == null) return;
        dirtySurface.add(SurfaceCache.key(x, z));
        if (dirtySurface.size() > 2048)
            dirtySurface.removeIf(key -> tiles.get((int) (key >> 32) << 4, (int) (long) key << 4) == null);
    }

    public static void tick(Minecraft client) {
        var atlas = current(client);
        if (atlas == null || client.player.isSpectator()) return;
        var position = client.player.blockPosition();
        atlas.recordPlayer(position.getX(), position.getZ());
        if (atlas.directory == null) atlas.capture(position.getX(), position.getZ());
        if (System.nanoTime() - atlas.lastWrite > 2_000_000_000L) atlas.write();
    }

    public static void disconnect() {
        for (var atlas : DIMENSIONS.values()) {
            atlas.write();
            if (atlas.topImages != null) atlas.topImages.close();
            if (atlas.biomeImages != null) atlas.biomeImages.close();
        }
        DIMENSIONS.clear();
    }

    SurfaceTiles topImages() {
        if (topImages == null) topImages = new SurfaceTiles();
        return topImages;
    }

    MapTiles biomeImages() {
        if (biomeImages == null) biomeImages = new MapTiles(seed);
        return biomeImages;
    }

    private void biomeNeighborArrived(int chunkX, int chunkZ) {
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            long key = SurfaceCache.key((chunkX + dx) << 4, (chunkZ + dz) << 4);
            if (provisionalBiomes.contains(key)) refreshBiomes.add(key);
        }
    }

    private boolean capture(int x, int z) {
        long key = SurfaceCache.key(x, z);
        var previous = tiles.get(x, z);
        boolean resampleSurface = previous == null || dirtySurface.contains(key);
        if (!resampleSurface && !refreshBiomes.contains(key)) return false;
        int cx = x >> 4, cz = z >> 4;
        var chunks = level.getChunkSource();
        var chunk = chunks.getChunk(cx, cz, ChunkStatus.FULL, false);
        if (chunk == null) return false;
        refreshBiomes.remove(key);
        dirtySurface.remove(key);
        var neighbors = new LevelChunk[9];
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++)
            neighbors[(dz + 1) * 3 + dx + 1] = dx == 0 && dz == 0 ? chunk
                    : chunks.getChunk(cx + dx, cz + dz, ChunkStatus.FULL, false);
        var sampler = new AtlasBiomeSampler(level.getBiomeManager(), (qx, qy, qz) -> {
            int index = ((qz >> 2) - cz + 1) * 3 + (qx >> 2) - cx + 1;
            var neighbor = neighbors[index];
            return neighbor == null ? null : neighbor.getNoiseBiome(qx, qy, qz);
        }, chunk::getNoiseBiome);
        int startX = x & ~15, startZ = z & ~15;
        int[] colors = resampleSurface ? new int[256] : previous.colors();
        int[] heights = resampleSurface ? new int[256] : previous.heights();
        String[] blocks = resampleSurface ? new String[256] : previous.blocks();
        String[] biomes = new String[256];
        float[] temperatures = new float[256];
        float[] climate = resampleSurface ? new float[256] : previous.climate();
        if (resampleSurface) Arrays.fill(climate, Float.NaN);
        var biomeColors = new java.util.HashMap<String, Integer>();
        var pos = new BlockPos.MutableBlockPos();
        for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++) {
            int i = dz * 16 + dx;
            int y = resampleSurface ? chunk.getHeight(Heightmap.Types.WORLD_SURFACE, dx, dz) : heights[i];
            y = Math.max(level.getMinY(), y);
            pos.set(startX + dx, y, startZ + dz);
            if (resampleSurface) {
                var block = chunk.getBlockState(pos);
                if (block.isAir()) {
                    y = Math.max(level.getMinY(), y - 1);
                    block = chunk.getBlockState(pos.setY(y));
                }
                heights[i] = dimension == DimensionSpace.END && block.isAir() ? Integer.MIN_VALUE : y;
                colors[i] = com.wywf.verify.ReliefBlocks.surfaceColor(block, level, pos, level.getMinY(), chunk::getBlockState);
                blocks[i] = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block.getBlock()).toString();
            }
            var biome = sampler.at(pos);
            biomes[i] = biome.unwrapKey().map(id -> id.identifier().toString()).orElse("minecraft:plains");
            dev.diylib.client.render.DiyBlockColors.recordBiomeColor(biomeColors, biomes[i], biome.value());
            temperatures[i] = biome.value().getBaseTemperature();
        }
        if (sampler.provisional()) provisionalBiomes.add(key);
        else provisionalBiomes.remove(key);
        var updated = new SurfaceSnapshot(seed, startX, startZ, 16, colors, heights, blocks, biomes, temperatures, climate,
                true, biomeColors);
        if (previous == null) keep(updated);
        else if (!Arrays.equals(biomes, previous.biomes()) || !biomeColors.equals(previous.biomeColors())
                || resampleSurface && (!Arrays.equals(colors, previous.colors()) || !Arrays.equals(heights, previous.heights())
                || !Arrays.equals(blocks, previous.blocks()))) {
            tiles.putSavedTile(updated);
            revision++;
        }
        absent.remove(key);
        recordLoaded(key);
        return true;
    }

    private void recordLoaded(long key) {
        if (loaded.add(key) && index != null) pendingWrites.add(new AtlasHistory.Entry(key, AtlasHistory.LOADED));
        absent.remove(key);
    }

    private void recordPlayer(int x, int z) {
        long chunk = SurfaceCache.key(x, z);
        loaded.add(chunk);
        absent.remove(chunk);
        if (!AtlasHistory.addColumn(walked, x, z) || index == null) return;
        pendingWrites.add(new AtlasHistory.Entry((long)x << 32 | (z & 0xffffffffL), AtlasHistory.PLAYER_COLUMN));
    }

    private void keep(SurfaceSnapshot tile) {
        tiles.put(tile);
        if (provisionalBiomes.size() > 2048 || refreshBiomes.size() > 2048) {
            provisionalBiomes.removeIf(key -> tiles.get((int)(key >> 32) << 4, (int)(long)key << 4) == null);
            refreshBiomes.retainAll(provisionalBiomes);
        }
        revision++;
    }

    SurfaceCache surfaces() {
        return tiles;
    }

    boolean visitedStructure(com.wywf.map.StructureLayers.Marker marker) {
        return AtlasHistory.visitedStructure(legacyWalked, walked, marker);
    }

    private void readIndex(Minecraft client) {
        var history = AtlasHistory.read(index, dimension);
        client.execute(() -> {
            loaded.addAll(history.loaded());
            legacyWalked.addAll(history.legacyWalked());
            history.columns().forEach((key, columns) ->
                    walked.computeIfAbsent(key, ignored -> new BitSet(256)).or(columns));
            revision++;
        });
    }

    private void write() {
        lastWrite = System.nanoTime();
        if (pendingWrites.isEmpty()) return;
        var batch = List.copyOf(pendingWrites);
        pendingWrites.clear();
        IO.execute(() -> {
            try {
                AtlasHistory.append(index, dimension, batch);
            } catch (IOException error) {
                WYWFClient.LOGGER.debug("Could not save WyWF visited chunks", error);
                Minecraft.getInstance().execute(() -> pendingWrites.addAll(batch));
            }
        });
    }

    long revision() {
        return revision;
    }

    Map<Long, SurfaceSnapshot> visible(boolean sampleLoaded, int minX, int minZ, int maxX, int maxZ,
                                       double focusX, double focusZ) {
        var client = Minecraft.getInstance();
        if ((sampleLoaded || !dirtySurface.isEmpty()) && client.player != null)
            captureLoaded(client, sampleLoaded, minX, minZ, maxX, maxZ, focusX, focusZ);
        Map<Long, SurfaceSnapshot> visible = new LinkedHashMap<>();
        tiles.protect(new com.wywf.verify.SurfaceWindow(minX, minZ, maxX - minX + 1, maxZ - minZ + 1));
        for (var tile : tiles.tiles()) {
            if (tile.x() >= minX && tile.x() <= maxX && tile.z() >= minZ && tile.z() <= maxZ)
                visible.put(SurfaceCache.key(tile.x(), tile.z()), tile);
        }
        if (directory != null && dimension != null && !reading) {
            var missing = new ArrayList<Long>();
            for (long key : loaded) {
                int x = (int)(key >> 32) << 4, z = (int)key << 4;
                if (x >= minX && x <= maxX && z >= minZ && z <= maxZ && tiles.get(x, z) == null && !absent.contains(key))
                    missing.add(key);
            }
            missing.sort(Comparator.comparingDouble(key -> Math.hypot(((int)(key >> 32) << 4) - focusX, ((int)(long)key << 4) - focusZ)));
            if (!missing.isEmpty()) {
                reading = true;
                var batch = List.copyOf(missing.subList(0, Math.min(16, missing.size())));
                var biomes = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BIOME);
                IO.execute(() -> {
                    Map<Long, SurfaceSnapshot> found;
                    try { found = SavedSurfaceReader.readVisited(directory, seed, dimension, batch, biomes); }
                    catch (RuntimeException error) {
                        WYWFClient.LOGGER.debug("Could not read the recorded map tiles", error);
                        Minecraft.getInstance().execute(() -> reading = false);
                        return;
                    }
                    var result = found;
                    Minecraft.getInstance().execute(() -> {
                        for (long key : batch) {
                            var tile = result.get(key);
                            if (tile != null) { if (tiles.get(tile.x(), tile.z()) == null) keep(tile); }
                            else absent.add(key);
                        }
                        reading = false;
                    });
                });
            }
        }
        return visible;
    }

    private void captureLoaded(Minecraft client, boolean sampleLoaded, int minX, int minZ, int maxX, int maxZ,
                               double focusX, double focusZ) {
        int radius = client.options.getEffectiveRenderDistance() * 16;
        int playerX = client.player.getBlockX() & ~15, playerZ = client.player.getBlockZ() & ~15;
        var candidates = new ArrayList<Long>();
        for (int z = Math.max(minZ, playerZ - radius); z <= Math.min(maxZ, playerZ + radius); z += 16)
            for (int x = Math.max(minX, playerX - radius); x <= Math.min(maxX, playerX + radius); x += 16) {
                long key = SurfaceCache.key(x, z);
                if ((dirtySurface.contains(key) || sampleLoaded && (tiles.get(x, z) == null || refreshBiomes.contains(key)))
                        && level.getChunkSource().hasChunk(x >> 4, z >> 4)) candidates.add(key);
            }
        candidates.sort(Comparator.comparingDouble(key ->
                Math.hypot(((int)(key >> 32) << 4) + 8 - focusX, ((int)(long)key << 4) + 8 - focusZ)));
        int budget = 4;
        for (long key : candidates)
            if (capture((int)(key >> 32) << 4, (int)key << 4) && --budget == 0) break;
    }
}
