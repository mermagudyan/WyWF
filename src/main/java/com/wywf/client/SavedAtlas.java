package com.wywf.client;

import com.wywf.core.DimensionSpace;
import com.wywf.core.MapBackground;
import com.wywf.map.MapViewport;
import com.wywf.map.StructureLayers;
import com.wywf.verify.SavedSurfaceReader;
import com.wywf.verify.SurfaceCache;
import com.wywf.verify.SurfaceSnapshot;
import com.wywf.verify.SurfaceWindow;
import net.minecraft.core.HolderGetter;
import net.minecraft.world.level.biome.Biome;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

final class SavedAtlas {
    private final Path world;
    private final long seed;
    private final Map<DimensionSpace, History> dimensions = new EnumMap<>(DimensionSpace.class);

    private static final class History {
        final CompletableFuture<AtlasHistory.Chunks> index;
        final SurfaceCache surfaces = new SurfaceCache(2048);
        final Set<Long> absent = new HashSet<>();
        CompletableFuture<Map<Long, SurfaceSnapshot>> read;
        SurfaceWindow diskWindow;
        CompletableFuture<Set<Long>> diskIndex;

        History(Path world, DimensionSpace dimension) {
            index = MapBackground.io(() -> AtlasHistory.read(AtlasHistory.index(world), dimension));
        }
    }

    SavedAtlas(Path world, long seed) {
        this.world = world;
        this.seed = seed;
    }

    private History history(DimensionSpace dimension) {
        return dimensions.computeIfAbsent(dimension, key -> new History(world, key));
    }

    boolean visitedStructure(DimensionSpace dimension, StructureLayers.Marker marker) {
        var index = history(dimension).index;
        var chunks = index.isCompletedExceptionally() ? null : index.getNow(null);
        return chunks != null && AtlasHistory.visitedStructure(chunks.legacyWalked(), chunks.columns(), marker);
    }

    SurfaceCache surfaces(DimensionSpace dimension) {
        return history(dimension).surfaces;
    }

    void request(DimensionSpace dimension, MapViewport view, Supplier<HolderGetter<Biome>> biomes) {
        var history = history(dimension);
        if (history.read != null) return;
        var window = SurfaceWindow.around(view, 2048);
        if (!window.equals(history.diskWindow)) {
            if (history.diskIndex != null) history.diskIndex.cancel(false);
            history.diskWindow = window;
            history.diskIndex = MapBackground.io(() -> com.wywf.verify.SavedRegions.chunks(world, dimension, window));
            return;
        }
        if (!history.diskIndex.isDone() || history.diskIndex.isCompletedExceptionally()) return;
        var loaded = history.diskIndex.getNow(Set.of());
        if (loaded.isEmpty()) return;
        history.surfaces.protect(window);
        var missing = new ArrayList<Long>();
        for (long key : loaded) {
            int x = (int)(key >> 32) << 4, z = (int)key << 4;
            if (window.contains(x, z) && !history.absent.contains(key) && history.surfaces.get(x, z) == null)
                missing.add(key);
        }
        if (missing.isEmpty()) return;
        missing.sort(Comparator.comparingDouble(key ->
                Math.hypot(((int)(key >> 32) << 4) + 8 - view.x(), ((int)(long)key << 4) + 8 - view.z())));
        var batch = List.copyOf(missing.subList(0, Math.min(32, missing.size())));
        var registry = biomes.get();
        history.read = MapBackground.io(() -> SavedSurfaceReader.readVisited(world, seed, dimension, batch, registry));
        history.read.whenCompleteAsync((result, error) -> {
            history.read = null;
            if (error != null) return;
            for (long key : batch) {
                var tile = result.get(key);
                if (tile == null) history.absent.add(key);
                else history.surfaces.put(tile);
            }
        }, net.minecraft.client.Minecraft.getInstance());
    }
}
