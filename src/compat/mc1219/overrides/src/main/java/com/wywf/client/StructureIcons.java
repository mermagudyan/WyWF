package com.wywf.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class StructureIcons {
    private static final Map<String, ResourceLocation> TEXTURES = Stream.of(
            "abandoned_camp",
            "abandoned_camp_bamboo_jungle",
            "abandoned_camp_birch_forest",
            "abandoned_camp_cherry_grove",
            "abandoned_camp_dappled_forest",
            "abandoned_camp_flower_forest",
            "abandoned_camp_forest",
            "abandoned_camp_meadow",
            "abandoned_camp_old_growth_birch_forest",
            "abandoned_camp_old_growth_pine_taiga",
            "abandoned_camp_old_growth_spruce_taiga",
            "abandoned_camp_pale_garden",
            "abandoned_camp_savanna",
            "abandoned_camp_snowy_taiga",
            "abandoned_camp_sparse_jungle",
            "abandoned_camp_swamp",
            "abandoned_camp_taiga",
            "abandoned_camp_windswept_forest",
            "abandoned_camp_wooded_badlands",
            "ancient_city",
            "desert_pyramid",
            "end_city",
            "igloo",
            "jungle_pyramid",
            "jungle_temple",
            "mineshaft",
            "mineshaft_mesa",
            "monument",
            "nether_fossil",
            "ocean_monument",
            "ocean_ruin_cold",
            "ocean_ruin_warm",
            "ocean_ruins",
            "pillager_outpost",
            "ruined_portal",
            "ruined_portal_desert",
            "ruined_portal_jungle",
            "ruined_portal_mountain",
            "ruined_portal_nether",
            "ruined_portal_ocean",
            "ruined_portal_swamp",
            "shipwreck",
            "shipwreck_beached",
            "smithy",
            "swamp_hut",
            "trail_ruins",
            "village",
            "village_desert",
            "village_plains",
            "village_savanna",
            "village_snowy",
            "village_taiga"
    ).collect(Collectors.toUnmodifiableMap(id -> "minecraft:" + id,
            id -> ResourceLocation.fromNamespaceAndPath("wywf", "textures/gui/structure_icon/" + id + ".png")));

    private StructureIcons() {}

    static boolean has(String id) { return available(TEXTURES.get(id)); }

    private static boolean available(ResourceLocation sprite) {
        return sprite != null && Minecraft.getInstance().getResourceManager().getResource(sprite).isPresent();
    }

    static boolean draw(GuiGraphics graphics, String id, int x, int y) {
        var sprite = TEXTURES.get(id);
        if (!available(sprite)) return false;
        graphics.blit(RenderPipelines.GUI_TEXTURED, sprite, x, y, 0, 0, 16, 16, 32, 32, 32, 32, 0xFFFFFFFF);
        return true;
    }
}
