package com.wywf.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.wywf.core.DimensionSpace;
import com.wywf.core.MapBackground;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

import static org.lwjgl.opengl.GL32C.*;

final class PlatformReliefGpu implements ReliefGpu {
    private static final int INSTANCE_BYTES = ReliefGpuGeometry.WORDS * Integer.BYTES;
    private static final int FACES_PER_UPLOAD = 98_304;
    private static final int INDEXED_QUADS = 16_383;
    private static final int UNIFORM_BYTES = 6 * 4 * Float.BYTES;
    private static final AtomicLong IDS = new AtomicLong();

    private final ResourceLocation textureId = ResourceLocation.fromNamespaceAndPath("wywf", "relief/gpu/" + IDS.incrementAndGet());
    private final ReliefOpenGlDisplay sceneDisplay = new ReliefOpenGlDisplay(textureId);
    private final ReliefOpenGlDisplay outlineDisplay = new ReliefOpenGlDisplay(textureId.withSuffix("_outline"));
    private final DimensionSpace dimension;
    private final Batch[] selected = new Batch[ReliefGpuGeometry.DIRECTIONS];
    private volatile ReliefRaster.Outline requestedOutline;
    private ReliefRaster.Outline renderedOutline;
    private CompletableFuture<ReliefGpuGeometry.Plan> outlinePreparation;
    private ReliefOpenGl.Frame outlineMask, outlineImage, target, opaque;
    private ReliefOpenGl.Program terrainProgram, overlayProgram, rimProgram, maskProgram, outlineProgram;
    private int uniform, vao, indices, maxTextureBuffer;
    private ByteBuffer staging;
    private volatile ReliefMesh requested;
    private boolean slice;
    private CompletableFuture<ReliefGpuGeometry.Plan> preparation;
    private final Batch[] terrain = new Batch[ReliefGpuGeometry.DIRECTIONS];
    private final Batch overlays = new Batch(), rim = new Batch();
    private boolean[] visible, eyeChunks;
    private boolean eyeVisible;
    private long eyeDrawAt;
    private int ice, eye, empty;

    private PlatformReliefGpu(DimensionSpace dimension) {
        this.dimension = dimension;
        for (int direction = 0; direction < terrain.length; direction++) {
            terrain[direction] = new Batch();
            selected[direction] = new Batch();
        }
    }

    static void register() {}

    static boolean available() {
        return RenderSystem.isOnRenderThread() && ReliefOpenGl.available();
    }

    static ReliefGpu create(DimensionSpace dimension) { return new PlatformReliefGpu(dimension); }

    @Override
    public boolean render(ReliefMesh mesh, int width, int height, int fog, float centerY,
                          double yaw, double pitch, double zoom, double panX, double panY, boolean slice,
                          ReliefRaster.Outline outline, int originX, int originZ) {
        if (mesh.faces().length == 0) return false;
        boolean rendered;
        try (var state = new ReliefOpenGl.State()) {
            rendered = renderFrame(mesh, width, height, fog, centerY, yaw, pitch, zoom, panX, panY, slice, outline, originX, originZ);
        }
        if (rendered) {
            sceneDisplay.update(target);
            if (outlineImage != null) outlineDisplay.update(outlineImage);
            else outlineDisplay.close();
        }
        return rendered;
    }

    private boolean renderFrame(ReliefMesh mesh, int width, int height, int fog, float centerY,
                                double yaw, double pitch, double zoom, double panX, double panY, boolean slice,
                                ReliefRaster.Outline outline, int originX, int originZ) {
        if (requested != mesh || this.slice != slice) {
            clearSelection();
            rim.close();
            if (ice != 0) glDeleteTextures(ice);
            ice = 0;
            this.slice = slice;
            requested = mesh;
            preparation = MapBackground.cpuResult(() -> ReliefGpuGeometry.prepare(mesh, dimension, slice,
                    () -> requested != mesh || Thread.currentThread().isInterrupted()));
        }
        if (preparation != null) {
            if (!preparation.isDone()) return false;
            var plan = preparation.join();
            preparation = null;
            initialize(plan);
        }
        if (outline != requestedOutline) {
            clearSelection();
            requestedOutline = outline;
            if (outline != null) outlinePreparation = MapBackground.cpuResult(() ->
                    ReliefGpuGeometry.prepare(mesh, dimension, slice, outline, originX, originZ, () ->
                            requested != mesh || requestedOutline != outline || Thread.currentThread().isInterrupted()));
        }
        if (outlinePreparation != null && outlinePreparation.isDone()) {
            var parts = outlinePreparation.join().terrain();
            outlinePreparation = null;
            for (int i = 0; i < parts.length; i++) selected[i].initialize(parts[i], maxTextureBuffer);
        }
        if (uploading()) {
            int budget = FACES_PER_UPLOAD;
            for (var batch : terrain) budget -= batch.upload(staging, budget);
            budget -= overlays.upload(staging, budget);
            rim.upload(staging, budget);
            if (uploading()) return false;
        }
        boolean translucent = overlays.count != 0;
        if (target == null || target.width != width || target.height != height || translucent != (opaque != null))
            resize(width, height, translucent);

        int selectedBudget = FACES_PER_UPLOAD;
        for (var batch : selected) selectedBudget -= batch.upload(staging, selectedBudget);

        double scale = Math.min(width, height) * .82 * zoom / mesh.side();
        float heightScale = slice ? .46f : 1;
        float depthRange = 2f * (mesh.side() + Math.max(Math.abs(centerY - mesh.minimum()),
                Math.abs(mesh.maximum() + 1 - centerY)) + 2);
        float sinYaw = (float)Math.sin(yaw), cosYaw = (float)Math.cos(yaw);
        float sinPitch = (float)Math.sin(pitch), cosPitch = (float)Math.cos(pitch);
        float fogWidth = dimension == DimensionSpace.END ? 0 : slice ? 12 - 8 * cosPitch * cosPitch : 12;
        long now = System.nanoTime();
        staging.clear().order(ByteOrder.nativeOrder());
        staging.putFloat(sinYaw).putFloat(cosYaw).putFloat(sinPitch).putFloat(cosPitch);
        staging.putFloat((float)(2 * scale / width)).putFloat((float)(2 * scale / height));
        staging.putFloat((float)(2 * panX)).putFloat((float)(2 * panY));
        staging.putFloat(mesh.side() * .5f).putFloat(centerY).putFloat(1 / depthRange).putFloat((float)scale);
        staging.putFloat((fog >>> 16 & 255) / 255f).putFloat((fog >>> 8 & 255) / 255f).putFloat((fog & 255) / 255f).putFloat(ice == 0 ? 1 : requested.iceWaterFog().stride());
        staging.putFloat(heightScale).putFloat(fogWidth).putFloat(dimension == DimensionSpace.OVERWORLD && mesh.sunlight() != null ? 1 : 0)
                .putFloat(depthRange);
        staging.putFloat(height).putFloat(PortalEye.phase(now)).putFloat(eyeChunks == null ? 0 : 1).putFloat(0);
        staging.flip();
        ReliefOpenGl.bindScene(uniform);
        glBufferSubData(GL_UNIFORM_BUFFER, 0, staging);
        glBindVertexArray(vao);
        glViewport(0, 0, width, height);
        selectChunks(mesh, width, height, scale, centerY, sinYaw, cosYaw, sinPitch, cosPitch * heightScale, panX, panY);

        eyeVisible = false;
        if (eyeChunks != null) for (int i = 0; i < eyeChunks.length; i++)
            if (eyeChunks[i] && (visible == null || visible[i])) { eyeVisible = true; break; }
        eyeDrawAt = now;
        int directions = ReliefGpuGeometry.facing(sinYaw, cosYaw, cosPitch);
        var base = translucent ? opaque : target;
        base.clear(fog, true);
        glEnable(GL_DEPTH_TEST);
        glDepthFunc(GL_LESS);
        terrainProgram.use();
        ReliefOpenGl.texture(1, GL_TEXTURE_2D, eyeChunks == null ? empty : eye);
        drawFacing(terrain, directions);
        if (!slice) rim.draw(null);
        if (translucent) {
            opaque.copyColorAndDepthTo(target);
            target.bind();
            overlayProgram.use();
            ReliefOpenGl.texture(1, GL_TEXTURE_2D, opaque.color);
            ReliefOpenGl.texture(2, GL_TEXTURE_2D, opaque.depth);
            ReliefOpenGl.texture(3, GL_TEXTURE_2D, ice == 0 ? empty : ice);
            overlays.draw(visible);
        }
        if (slice && rim.count != 0) drawRim();
        if (outline != null && outlinePreparation == null && !uploadingSelection())
            renderOutline(directions, outline);
        return true;
    }

    private void drawFacing(Batch[] batches, int facing) {
        while (facing != 0) {
            int direction = Integer.numberOfTrailingZeros(facing);
            batches[direction].draw(visible);
            facing &= facing - 1;
        }
    }

    private void drawRim() {
        rimProgram.use();
        glEnable(GL_BLEND);
        glDepthMask(false);
        rim.draw(null);
        glDepthMask(true);
        glDisable(GL_BLEND);
    }

    private void renderOutline(int directions, ReliefRaster.Outline outline) {
        if (outlineMask == null) {
            outlineMask = new ReliefOpenGl.Frame(target.width, target.height, false, target.depth);
            outlineImage = new ReliefOpenGl.Frame(target.width, target.height, false, 0);
        }
        if (maskProgram == null) maskProgram = new ReliefOpenGl.Program("relief_opaque", "relief_outline_mask", "ReliefFaces");
        if (outlineProgram == null) outlineProgram = new ReliefOpenGl.Program("relief_outline", "relief_outline", "SelectedMask", "SceneDepth");
        outlineMask.clear(0, false);
        maskProgram.use();
        glDepthFunc(GL_LEQUAL);
        glDepthMask(false);
        drawFacing(selected, directions);
        outlineImage.clear(0, false);
        outlineProgram.use();
        ReliefOpenGl.texture(0, GL_TEXTURE_2D, outlineMask.color);
        ReliefOpenGl.texture(1, GL_TEXTURE_2D, target.depth);
        glDisable(GL_DEPTH_TEST);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        renderedOutline = outline;
    }

    private void selectChunks(ReliefMesh mesh, int width, int height, double scale, float centerY,
                              float sinYaw, float cosYaw, float sinPitch, float vertical, double panX, double panY) {
        int[] heights = mesh.chunkHeights();
        if (heights == null) {
            visible = null;
            return;
        }
        int count = heights.length / 2, chunkSide = (mesh.side() + 15) / 16;
        if (visible == null || visible.length != count) visible = new boolean[count];
        double left = -width * (.5 + panX) / scale, right = left + width / scale;
        double top = -height * (.5 + panY) / scale, bottom = top + height / scale;
        double xHalf = 9 * (Math.abs(cosYaw) + Math.abs(sinYaw));
        double yHalf = xHalf * sinPitch;
        for (int chunk = 0; chunk < count; chunk++) {
            int min = heights[chunk * 2], max = heights[chunk * 2 + 1];
            if (min > max) {
                visible[chunk] = false;
                continue;
            }
            double x = chunk % chunkSide * 16 + 8 - mesh.side() * .5;
            double z = chunk / chunkSide * 16 + 8 - mesh.side() * .5;
            double u = cosYaw * x - sinYaw * z;
            double v = (sinYaw * x + cosYaw * z) * sinPitch;
            visible[chunk] = u + xHalf >= left && u - xHalf <= right
                    && v + yHalf - (min - centerY) * vertical >= top
                    && v - yHalf - (max + 1 - centerY) * vertical <= bottom;
        }
    }

    private void initialize(ReliefGpuGeometry.Plan plan) {
        if (staging == null) initializeGl();
        eyeChunks = plan.eyeChunks();
        if (eyeChunks != null && eye == 0) {
            try (var image = PortalEye.gpuAtlas()) {
                int[] pixels = LegacyGui.argbPixels(image);
                var rgba = MemoryUtil.memAlloc(pixels.length * Integer.BYTES);
                try {
                    for (int color : pixels)
                        rgba.put((byte)(color >>> 16)).put((byte)(color >>> 8)).put((byte)color).put((byte)(color >>> 24));
                    eye = ReliefOpenGl.rgbaTexture(image.getWidth(), image.getHeight(), rgba.flip());
                } finally {
                    MemoryUtil.memFree(rgba);
                }
            }
        }
        var field = requested.iceWaterFog();
        if (plan.overlays().count() > 0 && field != null) {
            var rgba = MemoryUtil.memAlloc(field.corners().length * Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN);
            try {
                rgba.asIntBuffer().put(field.corners());
                ice = ReliefOpenGl.rgbaTexture(field.stride(), field.stride(), rgba);
            } finally {
                MemoryUtil.memFree(rgba);
            }
        }
        for (int direction = 0; direction < terrain.length; direction++)
            terrain[direction].updateTerrain(plan.terrain()[direction], maxTextureBuffer);
        overlays.updateTerrain(plan.overlays(), maxTextureBuffer);
        rim.initialize(plan.rim(), maxTextureBuffer);
    }

    private void initializeGl() {
        terrainProgram = new ReliefOpenGl.Program("relief_opaque", "relief_opaque", "ReliefFaces", "EyePattern");
        overlayProgram = new ReliefOpenGl.Program("relief_opaque", "relief_overlay", "ReliefFaces",
                "OpaqueColor", "OpaqueDepth", "IceField");
        rimProgram = new ReliefOpenGl.Program("relief_opaque", "relief_rim", "ReliefFaces");
        maxTextureBuffer = glGetInteger(GL_MAX_TEXTURE_BUFFER_SIZE);
        staging = ByteBuffer.allocateDirect(FACES_PER_UPLOAD * INSTANCE_BYTES);
        uniform = glGenBuffers();
        glBindBuffer(GL_UNIFORM_BUFFER, uniform);
        glBufferData(GL_UNIFORM_BUFFER, UNIFORM_BYTES, GL_DYNAMIC_DRAW);
        vao = glGenVertexArrays();
        glBindVertexArray(vao);
        indices = glGenBuffers();
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, indices);
        var indexData = MemoryUtil.memAllocShort(INDEXED_QUADS * 6);
        try {
            for (int i = 0; i < INDEXED_QUADS * 4; i += 4) {
                indexData.put((short)i).put((short)(i + 1)).put((short)(i + 2));
                indexData.put((short)(i + 2)).put((short)(i + 3)).put((short)i);
            }
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, indexData.flip(), GL_STATIC_DRAW);
        } finally {
            MemoryUtil.memFree(indexData);
        }
        empty = ReliefOpenGl.rgbaTexture(1, 1, staging.clear().putInt(0).flip());
    }

    @Override public boolean hasOutline(ReliefRaster.Outline outline) {
        return outline != null && outline == renderedOutline;
    }

    @Override public boolean animating() {
        return (outlinePreparation != null && outlinePreparation.isDone()) || uploadingSelection()
                || eyeVisible && System.nanoTime() - eyeDrawAt > 66_000_000;
    }

    @Override public boolean uploading() {
        if (preparation != null || overlays.pending() || rim.pending()) return true;
        for (var batch : terrain) if (batch.pending()) return true;
        return false;
    }

    private boolean uploadingSelection() {
        for (var batch : selected) if (batch.data != null) return true;
        return false;
    }

    private void clearSelection() {
        requestedOutline = renderedOutline = null;
        if (outlinePreparation != null) outlinePreparation.cancel(false);
        outlinePreparation = null;
        for (var batch : selected) batch.close();
    }

    @Override public void discardMesh() {
        requested = null;
        clearSelection();
        if (preparation != null) preparation.cancel(false);
        preparation = null;
        for (var batch : terrain) batch.close();
        overlays.close();
        rim.close();
        if (ice != 0) glDeleteTextures(ice);
        ice = 0;
        eyeChunks = null;
        eyeVisible = false;
    }

    private void resize(int width, int height, boolean translucent) {
        closeTarget();
        target = new ReliefOpenGl.Frame(width, height, true, 0);
        if (translucent) opaque = new ReliefOpenGl.Frame(width, height, true, 0);
    }

    @Override public void draw(GuiGraphics graphics, int x, int y, int width, int height,
                               ReliefRaster.Outline outline, int outlineAlpha) {
        sceneDisplay.draw(graphics, x, y, width, height, 0xFFFFFFFF);
        if (outlineAlpha > 0 && hasOutline(outline))
            outlineDisplay.draw(graphics, x, y, width, height, outlineAlpha << 24 | 0xFFFFFF);
    }

    private void closeTarget() {
        renderedOutline = null;
        if (outlineMask != null) outlineMask.close();
        if (outlineImage != null) outlineImage.close();
        if (target != null) target.close();
        if (opaque != null) opaque.close();
        target = opaque = outlineMask = outlineImage = null;
    }

    @Override public void close() {
        sceneDisplay.close();
        outlineDisplay.close();
        closeTarget();
        discardMesh();
        if (uniform != 0) glDeleteBuffers(uniform);
        if (indices != 0) glDeleteBuffers(indices);
        if (vao != 0) glDeleteVertexArrays(vao);
        if (empty != 0) glDeleteTextures(empty);
        if (eye != 0) glDeleteTextures(eye);
        uniform = indices = vao = empty = eye = 0;
        if (terrainProgram != null) terrainProgram.close();
        if (overlayProgram != null) overlayProgram.close();
        if (rimProgram != null) rimProgram.close();
        if (maskProgram != null) maskProgram.close();
        if (outlineProgram != null) outlineProgram.close();
        terrainProgram = overlayProgram = rimProgram = maskProgram = outlineProgram = null;
        staging = null;
    }

    private static final class Batch {
        private int[] data, offsets;
        private ReliefGpuSections.Signature uploadedSignature;
        private Batch[] sections;
        private int sectionChunks;

        void updateTerrain(ReliefGpuGeometry.Part part, int maxTextureBuffer) {
            var sourceOffsets = part.offsets();
            if (sourceOffsets == null) {
                close();
                initialize(part, maxTextureBuffer);
                return;
            }
            int chunks = sourceOffsets.length - 1;
            int length = (chunks + ReliefGpuSections.CHUNKS_PER_BUFFER - 1) / ReliefGpuSections.CHUNKS_PER_BUFFER;
            if (sections == null || sectionChunks != chunks) {
                close();
                sections = new Batch[length];
                sectionChunks = chunks;
                java.util.Arrays.setAll(sections, index -> new Batch());
            }
            count = part.count();
            ReliefGpuSections.update(part, sections, batch -> batch.uploadedSignature, (batch, replacement, signature) -> {
                batch.close();
                if (replacement != null) {
                    batch.initialize(replacement, maxTextureBuffer);
                    batch.uploadedSignature = signature;
                }
            });
        }

        boolean pending() {
            if (sections != null) {
                for (var batch : sections) if (batch.pending()) return true;
            }
            return data != null;
        }

        private int count, uploaded;
        private int instances, texture;

        void initialize(ReliefGpuGeometry.Part part, int maxTextureBuffer) {
            count = part.count();
            if (count == 0) return;
            data = part.data();
            offsets = part.offsets();
            int texels = Math.multiplyExact(count, ReliefGpuGeometry.WORDS);
            if (texels > maxTextureBuffer)
                throw new IllegalStateException("WyWF relief exceeds the OpenGL texture buffer size: " + texels);
            int bytes = Math.multiplyExact(count, INSTANCE_BYTES);
            instances = glGenBuffers();
            glBindBuffer(GL_ARRAY_BUFFER, instances);
            glBufferData(GL_ARRAY_BUFFER, bytes, GL_STATIC_DRAW);
            if (glGetBufferParameteri(GL_ARRAY_BUFFER, GL_BUFFER_SIZE) != bytes)
                throw new IllegalStateException("WyWF relief could not allocate " + bytes + " bytes of GPU geometry");
            texture = glGenTextures();
            ReliefOpenGl.texture(0, GL_TEXTURE_BUFFER, texture);
            glTexBuffer(GL_TEXTURE_BUFFER, GL_RGBA8, instances);
        }

        int upload(ByteBuffer staging, int budget) {
            if (sections != null) {
                int written = 0;
                for (var batch : sections) {
                    if (written == budget) break;
                    written += batch.upload(staging, budget - written);
                }
                return written;
            }
            if (data == null || budget <= 0) return 0;
            int written = Math.min(budget, count - uploaded);
            staging.clear();
            staging.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(data, uploaded * ReliefGpuGeometry.WORDS, written * ReliefGpuGeometry.WORDS);
            staging.limit(written * INSTANCE_BYTES);
            glBindBuffer(GL_ARRAY_BUFFER, instances);
            glBufferSubData(GL_ARRAY_BUFFER, (long)uploaded * INSTANCE_BYTES, staging);
            uploaded += written;
            if (uploaded == count) data = null;
            return written;
        }

        void draw(boolean[] visible) {
            if (sections != null) {
                for (int index = 0; index < sections.length; index++)
                    sections[index].draw(visible, index * ReliefGpuSections.CHUNKS_PER_BUFFER);
            } else draw(visible, 0);
        }

        private void draw(boolean[] visible, int baseChunk) {
            if (count == 0) return;
            ReliefOpenGl.texture(0, GL_TEXTURE_BUFFER, texture);
            if (offsets == null || visible == null) {
                drawRange(0, count);
                return;
            }
            int from = 0;
            for (int chunk = 0; chunk < offsets.length - 1; chunk++) {
                if (visible[baseChunk + chunk] || offsets[chunk] == offsets[chunk + 1]) continue;
                if (offsets[chunk] > from) drawRange(from, offsets[chunk]);
                from = offsets[chunk + 1];
            }
            if (count > from) drawRange(from, count);
        }

        private static void drawRange(int from, int end) {
            while (from < end) {
                int faces = Math.min(INDEXED_QUADS, end - from);
                glDrawElementsBaseVertex(GL_TRIANGLES, faces * 6, GL_UNSIGNED_SHORT, 0L, from * 4);
                from += faces;
            }
        }

        void close() {
            if (sections != null) {
                for (var part : sections) part.close();
                sections = null;
            }
            uploadedSignature = null;
            if (texture != 0) glDeleteTextures(texture);
            if (instances != 0) glDeleteBuffers(instances);
            texture = instances = 0;
            data = offsets = null;
            count = uploaded = 0;
        }
    }
}
