package com.wywf.client;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.wywf.core.DimensionSpace;
import com.wywf.core.MapBackground;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.OptionalInt;
import java.util.OptionalDouble;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

final class PlatformReliefGpu implements ReliefGpu {
    private static final String SCENE = "ReliefScene", COLOR = "OpaqueColor", DEPTH = "OpaqueDepth";
    private static final String ICE = "IceField", EYE = "EyePattern", FACES = "ReliefFaces";
    private static final int INSTANCE_BYTES = ReliefGpuGeometry.WORDS * Integer.BYTES;
    private static final int FACES_PER_UPLOAD = 98_304;
    private static final int UNIFORM_BYTES = 6 * 4 * Float.BYTES;
    private static final AtomicLong IDS = new AtomicLong();
    private static final RenderPipeline TERRAIN = pipeline("relief_opaque", false, false);
    private static final RenderPipeline OVERLAY = pipeline("relief_overlay", true, false);
    private static final RenderPipeline RIM = pipeline("relief_rim", false, true);
    private static final RenderPipeline OUTLINE_MASK = pipeline("relief_outline_mask", false, false);
    private static final RenderPipeline OUTLINE = RenderPipeline.builder()
            .withLocation(ResourceLocation.fromNamespaceAndPath("wywf", "pipeline/relief_outline"))
            .withVertexShader(ResourceLocation.fromNamespaceAndPath("wywf", "core/relief_outline"))
            .withFragmentShader(ResourceLocation.fromNamespaceAndPath("wywf", "core/relief_outline"))
            .withUniform(SCENE, UniformType.UNIFORM_BUFFER)
            .withSampler("SelectedMask").withSampler("SceneDepth")
            .withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
            .withDepthWrite(false).withCull(false).build();

    private final ResourceLocation textureId = ResourceLocation.fromNamespaceAndPath("wywf", "relief/gpu/" + IDS.incrementAndGet());
    private final ResourceLocation outlineId = textureId.withSuffix("_outline");
    private final DimensionSpace dimension;
    private final Batch[] selected = new Batch[ReliefGpuGeometry.DIRECTIONS];
    private volatile ReliefRaster.Outline requestedOutline;
    private ReliefRaster.Outline renderedOutline;
    private CompletableFuture<ReliefGpuGeometry.Plan> outlinePreparation;
    private TextureTarget outlineMask, outlineImage;
    private GpuBuffer uniform, vertexBinding;
    private TextureTarget target, opaque;
    private boolean registered;
    private ByteBuffer staging;
    private volatile ReliefMesh requested;
    private boolean slice;
    private CompletableFuture<ReliefGpuGeometry.Plan> preparation;
    private final Batch[] terrain = new Batch[ReliefGpuGeometry.DIRECTIONS];
    private final Batch overlays = new Batch(), rim = new Batch();
    private boolean[] visible, eyeChunks;
    private boolean eyeVisible;
    private long eyeDrawAt;
    private SampledTexture ice, emptyIce, eye, emptyEye;

    private PlatformReliefGpu(DimensionSpace dimension) {
        this.dimension = dimension;
        for (int direction = 0; direction < terrain.length; direction++) {
            terrain[direction] = new Batch();
            selected[direction] = new Batch();
        }
    }

    private static RenderPipeline pipeline(String name, boolean overlays, boolean blend) {
        var builder = RenderPipeline.builder()
                .withLocation(ResourceLocation.fromNamespaceAndPath("wywf", "pipeline/" + name))
                .withVertexShader(ResourceLocation.fromNamespaceAndPath("wywf", "core/relief_opaque"))
                .withFragmentShader(ResourceLocation.fromNamespaceAndPath("wywf", "core/" + name))
                .withUniform(SCENE, UniformType.UNIFORM_BUFFER)
                .withUniform(FACES, UniformType.TEXEL_BUFFER, TextureFormat.RGBA8)
                .withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.QUADS)
                .withDepthTestFunction(name.equals("relief_outline_mask")
                        ? DepthTestFunction.LEQUAL_DEPTH_TEST : DepthTestFunction.LESS_DEPTH_TEST)
                .withDepthWrite(!blend && !name.equals("relief_outline_mask")).withCull(false);
        if (overlays) builder.withSampler(COLOR).withSampler(DEPTH).withSampler(ICE);
        else if (!blend && !name.equals("relief_outline_mask")) builder.withSampler(EYE);
        if (blend) builder.withBlend(BlendFunction.TRANSLUCENT);
        return builder.build();
    }

    static void register() {
        // shader sources are loaded with the game resources and compiled on first use
    }

    static boolean available() { return true; }

    private static void requirePipeline(RenderPipeline pipeline) {
        var shaders = Minecraft.getInstance().getShaderManager();
        if (!RenderSystem.getDevice().precompilePipeline(pipeline, shaders::getShader).isValid())
            throw new IllegalStateException("Relief shader unavailable: " + pipeline.getLocation());
    }

    static ReliefGpu create(DimensionSpace dimension) { return new PlatformReliefGpu(dimension); }

    @Override
    public boolean render(ReliefMesh mesh, int width, int height, int fog, float centerY,
                          double yaw, double pitch, double zoom, double panX, double panY, boolean slice,
                          ReliefRaster.Outline outline, int originX, int originZ) {
        if (mesh.faces().length == 0) return false;
        requirePipeline(TERRAIN);
        requirePipeline(OVERLAY);
        requirePipeline(RIM);
        if (requested != mesh || this.slice != slice) {
            clearSelection();
            rim.close();
            if (ice != null) ice.close();
            ice = null;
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
        if (outline != null) {
            requirePipeline(OUTLINE_MASK);
            requirePipeline(OUTLINE);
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
            for (int i = 0; i < parts.length; i++) selected[i].initialize(parts[i]);
        }
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        if (uploading()) {
            int budget = FACES_PER_UPLOAD;
            for (var batch : terrain) budget -= batch.upload(encoder, staging, budget);
            budget -= overlays.upload(encoder, staging, budget);
            rim.upload(encoder, staging, budget);
            if (uploading()) return false;
        }
        boolean translucent = overlays.count != 0;
        if (target == null || target.width != width || target.height != height || translucent != (opaque != null))
            resize(width, height, translucent);

        int selectedBudget = FACES_PER_UPLOAD;
        for (var batch : selected) selectedBudget -= batch.upload(encoder, staging, selectedBudget);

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
        staging.putFloat((fog >>> 16 & 255) / 255f).putFloat((fog >>> 8 & 255) / 255f).putFloat((fog & 255) / 255f).putFloat(ice == null ? 1 : requested.iceWaterFog().stride());
        staging.putFloat(heightScale).putFloat(fogWidth).putFloat(dimension == DimensionSpace.OVERWORLD && mesh.sunlight() != null ? 1 : 0)
                .putFloat(depthRange);
        staging.putFloat(height).putFloat(PortalEye.phase(now)).putFloat(eyeChunks == null ? 0 : 1).putFloat(0);
        staging.flip();
        encoder.writeToBuffer(uniform.slice(), staging);
        selectChunks(mesh, width, height, scale, centerY, sinYaw, cosYaw, sinPitch, cosPitch * heightScale, panX, panY);

        eyeVisible = false;
        if (eyeChunks != null) for (int i = 0; i < eyeChunks.length; i++)
            if (eyeChunks[i] && (visible == null || visible[i])) { eyeVisible = true; break; }
        eyeDrawAt = now;
        int directions = ReliefGpuGeometry.facing(sinYaw, cosYaw, cosPitch);
        var base = translucent ? opaque : target;
        try (var pass = encoder.createRenderPass(() -> "WyWF relief terrain", base.getColorTextureView(),
                OptionalInt.of(fog), base.getDepthTextureView(), OptionalDouble.of(1))) {
            setup(pass, TERRAIN);
            pass.bindSampler(EYE, (eyeChunks == null ? emptyEye : eye).view);
            drawFacing(pass, terrain, directions);
            if (!slice) rim.draw(pass, null);
        }
        if (translucent) {
            encoder.copyTextureToTexture(opaque.getColorTexture(), target.getColorTexture(), 0, 0, 0, 0, 0, width, height);
            encoder.copyTextureToTexture(opaque.getDepthTexture(), target.getDepthTexture(), 0, 0, 0, 0, 0, width, height);
            try (var pass = encoder.createRenderPass(() -> "WyWF relief water and plants", target.getColorTextureView(),
                    OptionalInt.empty(), target.getDepthTextureView(), OptionalDouble.empty())) {
                setup(pass, OVERLAY);
                pass.bindSampler(ICE, (ice == null ? emptyIce : ice).view);
                pass.bindSampler(COLOR, opaque.getColorTextureView());
                pass.bindSampler(DEPTH, opaque.getDepthTextureView());
                overlays.draw(pass, visible);
            }
        }
        if (slice && rim.count != 0) {
            try (var pass = encoder.createRenderPass(() -> "WyWF Nether slice fog", target.getColorTextureView(),
                    OptionalInt.empty(), target.getDepthTextureView(), OptionalDouble.empty())) {
                setup(pass, RIM);
                rim.draw(pass, null);
            }
        }
        if (outline != null && outlinePreparation == null && !uploadingSelection())
            renderOutline(encoder, directions, outline);
        if (!registered) {
            Minecraft.getInstance().getTextureManager().register(textureId, new TargetTexture(target));
            registered = true;
        }
        return true;
    }

    private void drawFacing(RenderPass pass, Batch[] batches, int facing) {
        while (facing != 0) {
            int direction = Integer.numberOfTrailingZeros(facing);
            batches[direction].draw(pass, visible);
            facing &= facing - 1;
        }
    }

    private void renderOutline(CommandEncoder encoder, int directions, ReliefRaster.Outline outline) {
        if (outlineMask == null) {
            outlineMask = new TextureTarget("WyWF selected faces", target.width, target.height, false);
            outlineImage = new TextureTarget("WyWF structure outline", target.width, target.height, false);
            Minecraft.getInstance().getTextureManager().register(outlineId, new TargetTexture(outlineImage));
        }
        var transparent = OptionalInt.of(0);
        try (var pass = encoder.createRenderPass(() -> "WyWF selected faces", outlineMask.getColorTextureView(),
                transparent, target.getDepthTextureView(), OptionalDouble.empty())) {
            setup(pass, OUTLINE_MASK);
            drawFacing(pass, selected, directions);
        }
        try (var pass = encoder.createRenderPass(() -> "WyWF structure outline", outlineImage.getColorTextureView(), transparent)) {
            pass.setPipeline(OUTLINE);
            pass.setVertexBuffer(0, vertexBinding);
            pass.setUniform(SCENE, uniform);
            pass.bindSampler("SelectedMask", outlineMask.getColorTextureView());
            pass.bindSampler("SceneDepth", target.getDepthTextureView());
            pass.draw(0, 3);
        }
        renderedOutline = outline;
    }

    private void setup(RenderPass pass, RenderPipeline pipeline) {
        pass.setPipeline(pipeline);
        pass.setVertexBuffer(0, vertexBinding);
        pass.setUniform(SCENE, uniform);
    }

    private void selectChunks(ReliefMesh mesh, int width, int height, double scale, float centerY,
                              float sinYaw, float cosYaw, float sinPitch, float vertical, double panX, double panY) {
        int[] heights = mesh.chunkHeights();
        if (heights == null) {
            visible = null;
            return;
        }
        int count = heights.length / 2, chunkSide = Math.ceilDiv(mesh.side(), 16);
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
        var device = RenderSystem.getDevice();
        if (staging == null) {
            // This OpenGL backend binds slot zero even for a gl_VertexID-only shader.
            vertexBinding = device.createBuffer(() -> "WyWF relief vertex binding", GpuBuffer.USAGE_VERTEX, 4);
            staging = ByteBuffer.allocateDirect(FACES_PER_UPLOAD * INSTANCE_BYTES).order(ByteOrder.nativeOrder());
            uniform = device.createBuffer(() -> "WyWF relief scene", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, UNIFORM_BYTES);
        }
        eyeChunks = plan.eyeChunks();
        var encoder = device.createCommandEncoder();
        if (emptyEye == null) emptyEye = uploadInts(encoder, "WyWF empty portal texture", TextureFormat.RGBA8, 1, new int[]{0});
        if (eyeChunks != null && eye == null) {
            try (var image = PortalEye.gpuAtlas()) {
                eye = new SampledTexture("WyWF portal texture", TextureFormat.RGBA8, image.getWidth(), image.getHeight());
                encoder.writeToTexture(eye.texture, image);
            }
        }
        if (plan.overlays().count() > 0) {
            var field = requested.iceWaterFog();
            if (field != null) ice = uploadInts(encoder, "WyWF under ice", TextureFormat.RGBA8, field.stride(), field.corners());
            else if (emptyIce == null) emptyIce = uploadInts(encoder, "WyWF empty ice map", TextureFormat.RGBA8, 1, new int[]{0});
        }
        for (int direction = 0; direction < terrain.length; direction++) terrain[direction].updateTerrain(plan.terrain()[direction]);
        overlays.updateTerrain(plan.overlays());
        rim.initialize(plan.rim());
    }

    private static SampledTexture uploadInts(CommandEncoder encoder, String name, TextureFormat format, int size, int[] values) {
        var result = new SampledTexture(name, format, size, size);
        var data = org.lwjgl.system.MemoryUtil.memAlloc(values.length * Integer.BYTES);
        try {
            data.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(values);
            encoder.writeToTexture(result.texture, data.asIntBuffer(), NativeImage.Format.RGBA, 0, 0, 0, 0, size, size);
            return result;
        } catch (RuntimeException error) {
            result.close();
            throw error;
        } finally {
            org.lwjgl.system.MemoryUtil.memFree(data);
        }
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
        if (ice != null) ice.close();
        ice = null;
        eyeChunks = null;
        eyeVisible = false;
    }

    private void resize(int width, int height, boolean translucent) {
        closeTarget();
        target = new TextureTarget("WyWF relief", width, height, true);
        if (translucent)
            opaque = new TextureTarget("WyWF relief opaque layer", width, height, true);
    }

    @Override public void draw(GuiGraphics graphics, int x, int y, int width, int height,
                               ReliefRaster.Outline outline, int outlineAlpha) {
        if (registered) graphics.blit(textureId, x, y, x + width, y + height, 0, 1, 0, 1);
        if (outlineAlpha > 0 && outline != null && outline == renderedOutline && outlineImage != null)
            graphics.blit(RenderPipelines.GUI_TEXTURED, outlineId, x, y, 0, 0, width, height,
                    outlineImage.width, outlineImage.height, outlineImage.width, outlineImage.height, outlineAlpha << 24 | 0xFFFFFF);
    }

    private void closeTarget() {
        renderedOutline = null;
        if (outlineImage != null) {
            Minecraft.getInstance().getTextureManager().release(outlineId);
            outlineImage.destroyBuffers();
            outlineImage = null;
        }
        if (outlineMask != null) {
            outlineMask.destroyBuffers();
            outlineMask = null;
        }
        if (registered) Minecraft.getInstance().getTextureManager().release(textureId);
        registered = false;
        if (target != null) target.destroyBuffers();
        if (opaque != null) opaque.destroyBuffers();
        target = opaque = null;
    }

    @Override public void close() {
        closeTarget();
        discardMesh();
        if (uniform != null) uniform.close();
        if (vertexBinding != null) vertexBinding.close();
        uniform = vertexBinding = null;
        if (emptyIce != null) emptyIce.close();
        if (emptyEye != null) emptyEye.close();
        if (eye != null) eye.close();
        emptyIce = emptyEye = eye = null;
        staging = null;
    }

    private static final class Batch {
        private int[] data, offsets;
        private ReliefGpuSections.Signature uploadedSignature;
        private Batch[] sections;
        private int sectionChunks;

        void updateTerrain(ReliefGpuGeometry.Part part) {
            var sourceOffsets = part.offsets();
            if (sourceOffsets == null) {
                close();
                initialize(part);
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
                    batch.initialize(replacement);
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
        private GpuBuffer instances;

        void initialize(ReliefGpuGeometry.Part part) {
            count = part.count();
            if (count == 0) return;
            data = part.data();
            offsets = part.offsets();
            instances = RenderSystem.getDevice().createBuffer(() -> "WyWF relief instances",
                    GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST, Math.multiplyExact(count, INSTANCE_BYTES));
        }

        int upload(CommandEncoder encoder, ByteBuffer staging, int budget) {
            if (sections != null) {
                int written = 0;
                for (var batch : sections) {
                    if (written == budget) break;
                    written += batch.upload(encoder, staging, budget - written);
                }
                return written;
            }
            if (data == null || budget <= 0) return 0;
            int written = Math.min(budget, count - uploaded);
            staging.clear();
            staging.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(data, uploaded * ReliefGpuGeometry.WORDS, written * ReliefGpuGeometry.WORDS);
            staging.limit(written * INSTANCE_BYTES);
            encoder.writeToBuffer(instances.slice(Math.multiplyExact(uploaded, INSTANCE_BYTES), staging.remaining()), staging);
            uploaded += written;
            if (uploaded == count) data = null;
            return written;
        }

        void draw(RenderPass pass, boolean[] visible) {
            if (sections != null) {
                for (int index = 0; index < sections.length; index++)
                    sections[index].draw(pass, visible, index * ReliefGpuSections.CHUNKS_PER_BUFFER);
            } else draw(pass, visible, 0);
        }

        private void draw(RenderPass pass, boolean[] visible, int baseChunk) {
            if (count == 0) return;
            pass.setUniform(FACES, instances);
            var indices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
            pass.setIndexBuffer(indices.getBuffer(Math.min(count, 32_768) * 6), indices.type());
            if (offsets == null || visible == null) {
                drawRange(pass, 0, count);
                return;
            }
            int from = 0;
            for (int chunk = 0; chunk < offsets.length - 1; chunk++) {
                if (visible[baseChunk + chunk] || offsets[chunk] == offsets[chunk + 1]) continue;
                if (offsets[chunk] > from) drawRange(pass, from, offsets[chunk]);
                from = offsets[chunk + 1];
            }
            if (count > from) drawRange(pass, from, count);
        }

        private static void drawRange(RenderPass pass, int from, int end) {
            while (from < end) {
                int faces = Math.min(32_768, end - from);
                pass.drawIndexed(from * 4, 0, faces * 6, 1);
                from += faces;
            }
        }

        void close() {
            if (sections != null) {
                for (var part : sections) part.close();
                sections = null;
            }
            uploadedSignature = null;
            if (instances != null) instances.close();
            instances = null;
            data = offsets = null;
            count = uploaded = 0;
        }
    }

    private static final class SampledTexture implements AutoCloseable {
        final GpuTexture texture;
        final GpuTextureView view;

        SampledTexture(String name, TextureFormat format, int width, int height) {
            var device = RenderSystem.getDevice();
            texture = device.createTexture(name, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    format, width, height, 1, 1);
            texture.setTextureFilter(FilterMode.NEAREST, false);
            view = device.createTextureView(texture);
        }

        @Override public void close() {
            view.close();
            texture.close();
        }
    }

    private static final class TargetTexture extends AbstractTexture {
        TargetTexture(TextureTarget target) {
            texture = target.getColorTexture();
            textureView = target.getColorTextureView();
            texture.setTextureFilter(FilterMode.NEAREST, false);
        }
        @Override public void close() {}
    }
}
