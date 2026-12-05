package com.wywf.client;

import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.textures.TextureFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;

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
            texture = new DisplayTexture(frame);
        }
    }

    private static final class DisplayTexture extends GlTexture {
        DisplayTexture(ReliefOpenGl.Frame frame) {
            super("WyWF relief", TextureFormat.RGBA8, frame.width, frame.height, 1, frame.color);
        }
    }
}
