package com.wywf.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

final class ReliefOpenGlDisplay implements AutoCloseable {
    private final ResourceLocation id;
    private ReliefOpenGl.Frame frame;

    ReliefOpenGlDisplay(ResourceLocation id) {
        this.id = id;
    }

    void update(ReliefOpenGl.Frame next) {
        if (next == frame) return;
        close();
        var texture = new TargetTexture(next);
        next.transferColor();
        Minecraft.getInstance().getTextureManager().register(id, texture);
        frame = next;
    }

    void draw(GuiGraphics graphics, int x, int y, int width, int height, int tint) {
        if (frame != null)
            LegacyGui.blit(graphics, id, x, y, 0, 0, width, height, frame.width, frame.height,
                    frame.width, frame.height, tint);
    }

    @Override public void close() {
        if (frame != null) Minecraft.getInstance().getTextureManager().release(id);
        frame = null;
    }

    private static final class TargetTexture extends AbstractTexture {
        TargetTexture(ReliefOpenGl.Frame frame) {
            id = frame.color;
        }

        // AbstractTexture has this hook on the first 1.21 renders.
        public void load(ResourceManager resources) {}
    }
}
