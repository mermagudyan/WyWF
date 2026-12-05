package com.wywf.client;

import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

public final class LegacyGui {
    private LegacyGui() {}

    record TypedCharacter(char value, int modifiers) {}


    public static int[] argbPixels(com.mojang.blaze3d.platform.NativeImage image) {
        int width = image.getWidth(), height = image.getHeight();
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++)
            pixels[y * width + x] = image.getPixel(x, y);
        return pixels;
    }

    static net.minecraft.client.gui.components.tabs.TabManager tabManager(
            java.util.function.Consumer<net.minecraft.client.gui.components.AbstractWidget> add,
            java.util.function.Consumer<net.minecraft.client.gui.components.AbstractWidget> remove,
            java.util.function.Consumer<net.minecraft.client.gui.components.tabs.Tab> onChange) {
        return new net.minecraft.client.gui.components.tabs.TabManager(add, remove) {
            @Override
            public void setCurrentTab(net.minecraft.client.gui.components.tabs.Tab tab, boolean sound) {
                var previous = getCurrentTab();
                super.setCurrentTab(tab, sound);
                if (tab != previous) onChange.accept(tab);
            }
        };
    }

    static void blit(GuiGraphics graphics, ResourceLocation id, int x, int y, float u, float v,
                     int width, int height, int textureWidth, int textureHeight) {
        graphics.blit(RenderPipelines.GUI_TEXTURED, id, x, y, u, v, width, height, textureWidth, textureHeight);
    }

    static void blit(GuiGraphics graphics, ResourceLocation id, int x, int y, float u, float v,
                     int width, int height, int textureWidth, int textureHeight, int tint) {
        blit(graphics, id, x, y, u, v, width, height, width, height, textureWidth, textureHeight, tint);
    }

    static void blit(GuiGraphics graphics, ResourceLocation id, int x, int y, float u, float v, int width, int height,
                     int sourceWidth, int sourceHeight, int textureWidth, int textureHeight, int tint) {
        graphics.blit(RenderPipelines.GUI_TEXTURED, id, x, y, u, v, width, height, sourceWidth, sourceHeight, textureWidth, textureHeight, tint);
    }

    static void blitIcon(GuiGraphics graphics, ResourceLocation id, int x, int y,
                         int width, int height, int textureSize) {
        blit(graphics, id, x, y, 0, 0, width, height,
                textureSize, textureSize, textureSize, textureSize, 0xFFFFFFFF);
    }

    static void sprite(GuiGraphics graphics, ResourceLocation id, int x, int y, int width, int height) {
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, id, x, y, width, height);
    }

    static void sprite(GuiGraphics graphics, ResourceLocation id, int x, int y, int width, int height, int tint) {
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, id, x, y, width, height, tint);
    }

    static void tile(GuiGraphics graphics, ResourceLocation id, int x, int y, int width, int height) {
        for (int dy = 0; dy < height; dy += 16) for (int dx = 0; dx < width; dx += 16)
            graphics.blit(RenderPipelines.GUI_TEXTURED, id, x + dx, y + dy, 0, 0, Math.min(16, width - dx), Math.min(16, height - dy), 16, 16);
    }
}
