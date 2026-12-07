package com.wywf.client;

import com.wywf.core.*;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;

final class SearchHistoryContext {
    private static final SearchHistory STORE = new SearchHistory(net.fabricmc.loader.api.FabricLoader.getInstance()
            .getConfigDir().resolve("wywf/search-history.json"));

    static SearchHistory store() { return STORE; }

    static boolean canReuseVerification(CreateWorldScreen creator) {
        // external packs can change content while keeping the same id
        return creator.getUiState().getSettings().dataConfiguration().dataPacks().getEnabled().stream()
                .allMatch(pack -> pack.equals("vanilla")
                        || net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded(pack));
    }
    static String key(CreateWorldScreen creator, ParsedQuery query, SearchConfig config) {
        var ui = creator.getUiState();
        var context = ui.getSettings();
        JsonElement dimensions = WorldDimensions.CODEC.codec().encodeStart(RegistryOps.create(JsonOps.INSTANCE,
                context.worldgenLoadContext()), context.selectedDimensions()).getOrThrow(false, error -> { throw new IllegalStateException(error); });
        JsonElement data = WorldDataConfiguration.CODEC.encodeStart(JsonOps.INSTANCE, context.dataConfiguration())
                .result().orElseThrow(() -> new IllegalStateException("Cannot encode world data configuration"));
        String environment = net.minecraft.SharedConstants.getCurrentVersion().getId() + "|" + ui.isGenerateStructures()
                + "|" + canonical(data) + "|" + canonical(dimensions);
        return SearchHistory.key(java.util.UUID.nameUUIDFromBytes(environment.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString(), query, config);
    }
    private static JsonElement canonical(JsonElement element) {
        if (element instanceof JsonObject object) {
            var sorted = new JsonObject();
            object.entrySet().stream().sorted(java.util.Map.Entry.comparingByKey())
                    .forEach(entry -> sorted.add(entry.getKey(), canonical(entry.getValue())));
            return sorted;
        }
        if (element instanceof JsonArray array) {
            var ordered = new JsonArray();
            array.forEach(value -> ordered.add(canonical(value)));
            return ordered;
        }
        return element;
    }

    private SearchHistoryContext() {}
}
