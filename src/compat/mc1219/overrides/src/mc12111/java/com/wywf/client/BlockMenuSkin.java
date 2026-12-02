package com.wywf.client;

import dev.diylib.client.ui.DiyBlockPanel;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.ResourceLocation;

enum BlockMenuSkin {
    STONE, DEEPSLATE, NETHERRACK, DIRT, GRAVEL, SANDSTONE, TUFF, QUARTZ, DIAMOND, PRISMARINE;

    private final DiyBlockPanel style = DiyBlockPanel.valueOf(name());

    private static final ResourceLocation DIRT_TEXTURE = ResourceLocation.withDefaultNamespace("textures/block/dirt.png");
    private static final ResourceLocation GRASS_SIDE = ResourceLocation.withDefaultNamespace("textures/block/grass_block_side.png");
    private static final ResourceLocation GRASS_OVERLAY = ResourceLocation.withDefaultNamespace("textures/block/grass_block_side_overlay.png");

    static void drawEarth(GuiGraphics graphics, int x, int y, int width, int height, boolean grass) {
        if (width <= 0 || height <= 0) return;
        repeat(graphics, DIRT_TEXTURE, x, y, width, height);
        if (!grass) return;
        repeat(graphics, GRASS_SIDE, x, y, width, Math.min(16, height));
        graphics.enableScissor(x, y, x + width, y + height);
        for (int dx = 0; dx < width; dx += 16)
            graphics.blit(RenderPipelines.GUI_TEXTURED, GRASS_OVERLAY,
                    x + dx, y, 0, 0, 16, 16, 16, 16, 0xFF83B95E);
        graphics.disableScissor();
    }

    private static void repeat(GuiGraphics graphics, ResourceLocation id, int x, int y, int width, int height) {
        for (int dy = 0; dy < height; dy += 16) for (int dx = 0; dx < width; dx += 16) {
            graphics.blit(RenderPipelines.GUI_TEXTURED, id, x + dx, y + dy, 0, 0,
                    Math.min(16, width - dx), Math.min(16, height - dy), 16, 16);
        }
    }

    static BlockMenuSkin random() { return valueOf(DiyBlockPanel.random().name()); }

    void draw(GuiGraphics graphics, int x, int y, int width, int height, long seed) {
        style.draw(graphics, x, y, width, height, seed);
    }

    dev.diylib.client.ui.DiyModal.Panel modal(int first, int last, java.util.function.IntSupplier overlay) {
        return style.modal(first, last, overlay);
    }

    static void panel(GuiGraphics graphics, BlockMenuSkin skin, int x, int y, int width, int height,
                      int first, int last) {
        DiyBlockPanel.panel(graphics, skin.style, x, y, width, height, first, last);
    }
}
