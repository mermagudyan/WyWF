package com.wywf.client;

import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryStack;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import static org.lwjgl.opengl.GL32C.*;

final class ReliefOpenGl {
    private static final int UNIFORM_SLOT = 0;
    private static final int TEXTURE_UNITS = 4;
    private static final int[] ENABLES = {GL_SCISSOR_TEST, GL_DEPTH_TEST, GL_CULL_FACE, GL_BLEND,
            GL_STENCIL_TEST, GL_COLOR_LOGIC_OP, GL_PRIMITIVE_RESTART};
    private static final int[] UNPACK = {GL_UNPACK_ALIGNMENT, GL_UNPACK_ROW_LENGTH, GL_UNPACK_IMAGE_HEIGHT,
            GL_UNPACK_SKIP_PIXELS, GL_UNPACK_SKIP_ROWS, GL_UNPACK_SKIP_IMAGES};

    private ReliefOpenGl() {}

    static boolean available() {
        try {
            return GL.getCapabilities().OpenGL32;
        } catch (IllegalStateException unavailable) {
            return false;
        }
    }

    static void bindScene(int uniform) {
        glBindBufferBase(GL_UNIFORM_BUFFER, UNIFORM_SLOT, uniform);
    }

    static void texture(int unit, int target, int texture) {
        glActiveTexture(GL_TEXTURE0 + unit);
        glBindTexture(target, texture);
    }

    static int rgbaTexture(int width, int height, ByteBuffer rgba) {
        int id = glGenTextures();
        texture(0, GL_TEXTURE_2D, id);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, rgba);
        return id;
    }

    static final class Frame implements AutoCloseable {
        final int width, height, color, depth, fbo;
        private final boolean ownsDepth;
        private boolean ownsColor = true;

        Frame(int width, int height, boolean useDepth, int sharedDepth) {
            this.width = width;
            this.height = height;
            color = rgbaTexture(width, height, null);
            ownsDepth = useDepth && sharedDepth == 0;
            depth = ownsDepth ? glGenTextures() : sharedDepth;
            if (ownsDepth) {
                texture(0, GL_TEXTURE_2D, depth);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);
                glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT32F, width, height, 0,
                        GL_DEPTH_COMPONENT, GL_FLOAT, (ByteBuffer)null);
            }
            fbo = glGenFramebuffers();
            bind();
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, color, 0);
            if (depth != 0)
                glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depth, 0);
            int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
            if (status != GL_FRAMEBUFFER_COMPLETE) {
                close();
                throw new IllegalStateException("WyWF relief framebuffer status " + Integer.toHexString(status));
            }
        }

        void bind() {
            glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        }

        void clear(int argb, boolean clearDepth) {
            bind();
            try (var stack = MemoryStack.stackPush()) {
                glClearBufferfv(GL_COLOR, 0, stack.floats((argb >>> 16 & 255) / 255f,
                        (argb >>> 8 & 255) / 255f, (argb & 255) / 255f, (argb >>> 24) / 255f));
                if (clearDepth) glClearBufferfv(GL_DEPTH, 0, stack.floats(1f));
            }
        }

        void copyColorAndDepthTo(Frame destination) {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, destination.fbo);
            glBlitFramebuffer(0, 0, width, height, 0, 0, width, height,
                    GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT, GL_NEAREST);
        }

        void transferColor() {
            ownsColor = false;
        }

        @Override public void close() {
            glDeleteFramebuffers(fbo);
            if (ownsDepth) glDeleteTextures(depth);
            if (ownsColor) glDeleteTextures(color);
        }
    }

    static final class Program implements AutoCloseable {
        private final int id;

        Program(String vertex, String fragment, String... samplers) {
            int v = compile(GL_VERTEX_SHADER, vertex, ".vsh");
            int f = 0;
            int program = 0;
            try {
                f = compile(GL_FRAGMENT_SHADER, fragment, ".fsh");
                program = glCreateProgram();
                glAttachShader(program, v);
                glAttachShader(program, f);
                glLinkProgram(program);
                if (glGetProgrami(program, GL_LINK_STATUS) == GL_FALSE)
                    throw new IllegalStateException(fragment + ": " + glGetProgramInfoLog(program));
                glUseProgram(program);
                int scene = glGetUniformBlockIndex(program, "ReliefScene");
                if (scene != GL_INVALID_INDEX) glUniformBlockBinding(program, scene, UNIFORM_SLOT);
                for (int unit = 0; unit < samplers.length; unit++)
                    glUniform1i(glGetUniformLocation(program, samplers[unit]), unit);
                id = program;
            } catch (RuntimeException error) {
                if (program != 0) glDeleteProgram(program);
                throw error;
            } finally {
                if (f != 0) glDeleteShader(f);
                glDeleteShader(v);
            }
        }

        private static int compile(int type, String name, String extension) {
            String path = "/assets/wywf/shaders/core/" + name + extension;
            String source;
            try (var input = ReliefOpenGl.class.getResourceAsStream(path)) {
                if (input == null) throw new IllegalStateException("Missing WyWF shader " + path);
                source = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException error) {
                throw new UncheckedIOException(path, error);
            }
            int shader = glCreateShader(type);
            glShaderSource(shader, source);
            glCompileShader(shader);
            if (glGetShaderi(shader, GL_COMPILE_STATUS) == GL_FALSE) {
                String log = glGetShaderInfoLog(shader);
                glDeleteShader(shader);
                throw new IllegalStateException(path + ": " + log);
            }
            return shader;
        }

        void use() {
            glUseProgram(id);
        }

        @Override public void close() {
            glDeleteProgram(id);
        }
    }

    // Minecraft caches parts of the GL state. Restore raw bindings without changing its cache.
    static final class State implements AutoCloseable {
        private final int drawFbo = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
        private final int readFbo = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        private final int program = glGetInteger(GL_CURRENT_PROGRAM);
        private final int vao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        private final int array = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        private final int uniform = glGetInteger(GL_UNIFORM_BUFFER_BINDING);
        private final int scene = glGetIntegeri(GL_UNIFORM_BUFFER_BINDING, UNIFORM_SLOT);
        private final long sceneStart = glGetInteger64i(GL_UNIFORM_BUFFER_START, UNIFORM_SLOT);
        private final long sceneSize = glGetInteger64i(GL_UNIFORM_BUFFER_SIZE, UNIFORM_SLOT);
        private final int pixelBuffer = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        private final int activeTexture = glGetInteger(GL_ACTIVE_TEXTURE);
        private final int depthFunction = glGetInteger(GL_DEPTH_FUNC);
        private final boolean depthWrite = glGetBoolean(GL_DEPTH_WRITEMASK);
        private final int[] blend = {glGetInteger(GL_BLEND_SRC_RGB), glGetInteger(GL_BLEND_DST_RGB),
                glGetInteger(GL_BLEND_SRC_ALPHA), glGetInteger(GL_BLEND_DST_ALPHA),
                glGetInteger(GL_BLEND_EQUATION_RGB), glGetInteger(GL_BLEND_EQUATION_ALPHA)};
        private final int[] viewport = new int[4];
        private final boolean[] colorWrite = new boolean[4];
        private final int[] unpack = new int[UNPACK.length];
        private final boolean[] enabled = new boolean[ENABLES.length];
        private final int[] texture2d = new int[TEXTURE_UNITS];
        private final int textureBuffer;
        private final int[] samplers = GL.getCapabilities().OpenGL33 ? new int[TEXTURE_UNITS] : null;

        State() {
            try (var stack = MemoryStack.stackPush()) {
                var values = stack.mallocInt(4);
                glGetIntegerv(GL_VIEWPORT, values);
                values.get(viewport);
                var mask = stack.malloc(4);
                glGetBooleanv(GL_COLOR_WRITEMASK, mask);
                for (int i = 0; i < colorWrite.length; i++) colorWrite[i] = mask.get(i) != 0;
            }
            for (int i = 0; i < ENABLES.length; i++) {
                enabled[i] = glIsEnabled(ENABLES[i]);
                glDisable(ENABLES[i]);
            }
            for (int i = 0; i < UNPACK.length; i++) {
                unpack[i] = glGetInteger(UNPACK[i]);
                glPixelStorei(UNPACK[i], i == 0 ? 1 : 0);
            }
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            for (int i = 0; i < TEXTURE_UNITS; i++) {
                glActiveTexture(GL_TEXTURE0 + i);
                texture2d[i] = glGetInteger(GL_TEXTURE_BINDING_2D);
                if (samplers != null) {
                    samplers[i] = glGetInteger(GL33C.GL_SAMPLER_BINDING);
                    GL33C.glBindSampler(i, 0);
                }
            }
            glActiveTexture(GL_TEXTURE0);
            textureBuffer = glGetInteger(GL_TEXTURE_BINDING_BUFFER);
            glColorMask(true, true, true, true);
            glDepthMask(true);
            glBlendEquation(GL_FUNC_ADD);
            glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        }

        @Override public void close() {
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, drawFbo);
            glBindFramebuffer(GL_READ_FRAMEBUFFER, readFbo);
            glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            glUseProgram(program);
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, array);
            if (scene != 0 && sceneSize > 0) glBindBufferRange(GL_UNIFORM_BUFFER, UNIFORM_SLOT, scene, sceneStart, sceneSize);
            else bindScene(scene);
            glBindBuffer(GL_UNIFORM_BUFFER, uniform);
            for (int i = 0; i < TEXTURE_UNITS; i++) {
                texture(i, GL_TEXTURE_2D, texture2d[i]);
                if (samplers != null) GL33C.glBindSampler(i, samplers[i]);
            }
            texture(0, GL_TEXTURE_BUFFER, textureBuffer);
            glActiveTexture(activeTexture);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, pixelBuffer);
            for (int i = 0; i < UNPACK.length; i++) glPixelStorei(UNPACK[i], unpack[i]);
            glBlendEquationSeparate(blend[4], blend[5]);
            glBlendFuncSeparate(blend[0], blend[1], blend[2], blend[3]);
            glDepthFunc(depthFunction);
            glDepthMask(depthWrite);
            glColorMask(colorWrite[0], colorWrite[1], colorWrite[2], colorWrite[3]);
            for (int i = 0; i < ENABLES.length; i++) {
                if (enabled[i]) glEnable(ENABLES[i]);
                else glDisable(ENABLES[i]);
            }
        }
    }
}
