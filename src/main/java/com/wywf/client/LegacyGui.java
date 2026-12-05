package com.wywf.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

public final class LegacyGui {
    private LegacyGui() {}

    record TypedCharacter(char value, int modifiers) {}

    static int swapRedBlue(int argb) {
        return argb & 0xFF00FF00 | (argb & 0xFF) << 16 | argb >>> 16 & 0xFF;
    }


    public static int[] argbPixels(com.mojang.blaze3d.platform.NativeImage image) {
        int width = image.getWidth(), height = image.getHeight();
        int[] pixels = new int[width * height];
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++)
            pixels[y * width + x] = swapRedBlue(image.getPixelRGBA(x, y));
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
        graphics.blit(id, x, y, u, v, width, height, textureWidth, textureHeight);
    }

    static void blit(GuiGraphics graphics, ResourceLocation id, int x, int y, float u, float v,
                     int width, int height, int textureWidth, int textureHeight, int tint) {
        blit(graphics, id, x, y, u, v, width, height, width, height, textureWidth, textureHeight, tint);
    }

    static void blit(GuiGraphics graphics, ResourceLocation id, int x, int y, float u, float v, int width, int height,
                     int sourceWidth, int sourceHeight, int textureWidth, int textureHeight, int tint) {
        tinted(tint, () -> graphics.blit(id, x, y, width, height, u, v, sourceWidth, sourceHeight, textureWidth, textureHeight));
    }

    static void blitIcon(GuiGraphics graphics, ResourceLocation id, int x, int y,
                         int width, int height, int textureSize) {
        withIconBlend(() -> graphics.blit(id, x, y, width, height, 0, 0,
                textureSize, textureSize, textureSize, textureSize));
    }

    private static void withIconBlend(Runnable draw) {
        if (org.lwjgl.opengl.GL11.glIsEnabled(org.lwjgl.opengl.GL11.GL_BLEND)) {
            draw.run();
            return;
        }
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        try {
            draw.run();
        } finally {
            RenderSystem.disableBlend();
        }
    }

    static void sprite(GuiGraphics graphics, ResourceLocation id, int x, int y, int width, int height) {
        var texture = new ResourceLocation(id.getNamespace(), "textures/gui/sprites/" + id.getPath() + ".png");
        blitIcon(graphics, texture, x, y, width, height, 64);
    }

    static void sprite(GuiGraphics graphics, ResourceLocation id, int x, int y, int width, int height, int tint) {
        tinted(tint, () -> sprite(graphics, id, x, y, width, height));
    }

    static void tile(GuiGraphics graphics, ResourceLocation id, int x, int y, int width, int height) {
        for (int dy = 0; dy < height; dy += 16) for (int dx = 0; dx < width; dx += 16)
            graphics.blit(id, x + dx, y + dy, 0, 0, Math.min(16, width - dx), Math.min(16, height - dy), 16, 16);
    }

    private static void tinted(int tint, Runnable draw) {
        var original = RenderSystem.getShaderColor().clone();
        try {
            RenderSystem.setShaderColor((tint >>> 16 & 255) / 255f, (tint >>> 8 & 255) / 255f,
                    (tint & 255) / 255f, (tint >>> 24) / 255f);
            draw.run();
        } finally {
            RenderSystem.setShaderColor(original[0], original[1], original[2], original[3]);
        }
    }
}
