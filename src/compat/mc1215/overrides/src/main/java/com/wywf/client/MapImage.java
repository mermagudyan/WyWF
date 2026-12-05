package com.wywf.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import java.util.concurrent.atomic.AtomicLong;

final class MapImage implements AutoCloseable {
    private static final AtomicLong IDS = new AtomicLong();
    private final ResourceLocation id = ResourceLocation.fromNamespaceAndPath("wywf", "preview/" + IDS.incrementAndGet());
    private boolean registered;
    private NativeImage pixels;
    private DynamicTexture texture;
    private int width,height;

    void upload(int width, int height, int[] colors) {
        if(texture==null||this.width!=width||this.height!=height){
            close();
            pixels=new NativeImage(width,height,false);
            this.width=width;
            this.height=height;
            texture=new DynamicTexture(() -> "WyWF map", pixels);
                    Minecraft.getInstance().getTextureManager().register(id,texture);
            registered=true;
        }
        for(int y=0;y<height;y++)
            for(int x=0;x<width;x++)
                pixels.setPixel(x, y, colors[y * width + x]);
        texture.upload();
    }

    void draw(GuiGraphics g, int x, int y, int width, int height) {
        if (registered && width > 0 && height > 0) drawTinted(g, x, y, width, height, 0xFFFFFFFF);
    }

    void drawTinted(GuiGraphics g, int x, int y, int width, int height, int color) {
        if (registered && width > 0 && height > 0)
            LegacyGui.blit(g, id, x, y, 0, 0, width, height,
                    this.width, this.height, this.width, this.height, color);
    }

    void drawRegion(GuiGraphics g, int x, int y, int width, int height, float start, float end) {
        if (registered && width > 0 && height > 0) LegacyGui.blit(g, id, x, y, start * this.width, start * this.height, width, height,
                    Math.round((end - start) * this.width), Math.round((end - start) * this.height), this.width, this.height, 0xFFFFFFFF);
    }

    @Override public void close() {
        if (registered) {
            Minecraft.getInstance().getTextureManager().release(id);
            registered = false;
        }
        pixels=null;
        texture=null;
        width=height=0;
    }
}
