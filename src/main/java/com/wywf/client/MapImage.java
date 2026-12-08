package com.wywf.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.resources.Identifier;
import java.util.concurrent.atomic.AtomicLong;

final class MapImage implements AutoCloseable {
    private static final AtomicLong IDS = new AtomicLong();
    private final Identifier id = Identifier.fromNamespaceAndPath("wywf", "preview/" + IDS.incrementAndGet());
    private boolean registered;
    private NativeImage pixels;
    private TextureResources texture;
    private int width,height;

    void upload(int width, int height, int[] colors) {
        if(texture==null||this.width!=width||this.height!=height){
            close();
            pixels=new NativeImage(width,height,false);
            this.width=width;
            this.height=height;
        }
        for(int y=0;y<height;y++)
            for(int x=0;x<width;x++)
                pixels.setPixel(x,y,colors[y*width+x]);
        if (texture == null) {
            texture = TextureResources.from2dImage(() -> "WyWF map", pixels);
            Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(texture));
            registered = true;
        } else {
            var encoder = RenderSystem.getDevice().createCommandEncoder();
            pixels.writeToGpuTexture(encoder, texture.texture());
            encoder.submit();
        }
    }

    void draw(GuiGraphicsExtractor g, int x, int y, int width, int height) {
        if (registered && width > 0 && height > 0) g.blit(id, x, y, x + width, y + height, 0, 1, 0, 1);
    }

    void drawTinted(GuiGraphicsExtractor g, int x, int y, int width, int height, int color) {
        if (registered && width > 0 && height > 0)
            g.blit(GuiPipeline.TEXTURED, id, x, y, 0, 0, width, height,
                    this.width, this.height, this.width, this.height, color);
    }

    void drawRegion(GuiGraphicsExtractor g, int x, int y, int width, int height, float start, float end) {
        if (registered && width > 0 && height > 0) g.blit(id, x, y, x + width, y + height, start, end, start, end);
    }

    @Override public void close() {
        if (registered) {
            Minecraft.getInstance().getTextureManager().release(id);
            registered = false;
        }
        if (texture != null) texture.close();
        if (pixels != null) pixels.close();
        pixels=null;
        texture=null;
        width=height=0;
    }
}
