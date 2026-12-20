package dev.hyperion.upscaling;

import com.mojang.blaze3d.platform.GlStateManager;
import dev.hyperion.gl.shader.Shader;
import dev.hyperion.gl.shader.ShaderType;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;

/** One fullscreen EASU pass. It does not own or resize either render target. */
public final class Fsr1Pass implements AutoCloseable {
    private Shader shader;
    private int vertexArray;
    private int inputSamplerLocation = -1;
    private int inputSizeLocation = -1;
    private int outputSizeLocation = -1;
    private boolean initialized;

    public void initialize() {
        if (initialized) {
            return;
        }

        Shader newShader = null;
        int newVertexArray = 0;
        try {
            newShader = Shader.make()
                    .addSource(ShaderType.VERTEX, Fsr1ShaderSource.vertex())
                    .addSource(ShaderType.FRAGMENT, Fsr1ShaderSource.fragment())
                    .compile();
            if (newShader.getId() == 0) {
                throw new IllegalStateException("FSR1 shader program creation returned object 0");
            }
            newVertexArray = GL30C.glGenVertexArrays();
            if (newVertexArray == 0) {
                throw new IllegalStateException("FSR1 vertex array creation returned object 0");
            }

            inputSamplerLocation = GL20C.glGetUniformLocation(newShader.getId(), "hyperionInput");
            inputSizeLocation = GL20C.glGetUniformLocation(newShader.getId(), "hyperionInputSize");
            outputSizeLocation = GL20C.glGetUniformLocation(newShader.getId(), "hyperionOutputSize");
            if (inputSamplerLocation < 0 || inputSizeLocation < 0 || outputSizeLocation < 0) {
                throw new IllegalStateException("FSR1 shader uniforms were not found");
            }

            shader = newShader;
            vertexArray = newVertexArray;
            initialized = true;
        } catch (RuntimeException | Error e) {
            if (newVertexArray != 0) {
                try {
                    GL30C.glDeleteVertexArrays(newVertexArray);
                } catch (RuntimeException | Error cleanupError) {
                    e.addSuppressed(cleanupError);
                }
            }
            if (newShader != null) {
                try {
                    newShader.delete();
                } catch (RuntimeException | Error cleanupError) {
                    e.addSuppressed(cleanupError);
                }
            }
            throw e;
        }
    }

    public void render(int inputTexture, int inputWidth, int inputHeight,
                       int outputWidth, int outputHeight) {
        initialize();

        int previousProgram = GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
        int previousVertexArray = GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING);
        int previousActiveTexture = GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
        int[] previousViewport = new int[4];
        GL11C.glGetIntegerv(GL11C.GL_VIEWPORT, previousViewport);
        GlStateManager._activeTexture(GL13C.GL_TEXTURE0);
        int previousTexture0 = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);

        boolean previousBlend = GL11C.glIsEnabled(GL11C.GL_BLEND);
        boolean previousDepth = GL11C.glIsEnabled(GL11C.GL_DEPTH_TEST);
        boolean previousCull = GL11C.glIsEnabled(GL11C.GL_CULL_FACE);
        boolean previousScissor = GL11C.glIsEnabled(GL11C.GL_SCISSOR_TEST);
        boolean previousDepthMask = GL11C.glGetBoolean(GL11C.GL_DEPTH_WRITEMASK);
        int[] previousColorMask = new int[4];
        GL11C.glGetIntegerv(GL11C.GL_COLOR_WRITEMASK, previousColorMask);

        try {
            GlStateManager._glUseProgram(shader.getId());
            GlStateManager._glBindVertexArray(vertexArray);
            GlStateManager._bindTexture(inputTexture);
            GlStateManager._disableBlend();
            GlStateManager._disableDepthTest();
            GlStateManager._disableCull();
            GlStateManager._disableScissorTest();
            GlStateManager._depthMask(false);
            GlStateManager._colorMask(true, true, true, true);
            GlStateManager._viewport(0, 0, outputWidth, outputHeight);

            GL20C.glUniform1i(inputSamplerLocation, 0);
            GL20C.glUniform2f(inputSizeLocation, inputWidth, inputHeight);
            GL20C.glUniform2f(outputSizeLocation, outputWidth, outputHeight);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
        } finally {
            GlStateManager._glUseProgram(previousProgram);
            GlStateManager._glBindVertexArray(previousVertexArray);
            GlStateManager._bindTexture(previousTexture0);
            GlStateManager._activeTexture(previousActiveTexture);

            restoreEnabled(GL11C.GL_BLEND, previousBlend);
            restoreEnabled(GL11C.GL_DEPTH_TEST, previousDepth);
            restoreEnabled(GL11C.GL_CULL_FACE, previousCull);
            restoreEnabled(GL11C.GL_SCISSOR_TEST, previousScissor);
            GlStateManager._depthMask(previousDepthMask);
            GlStateManager._colorMask(previousColorMask[0] != 0, previousColorMask[1] != 0,
                    previousColorMask[2] != 0, previousColorMask[3] != 0);
            GlStateManager._viewport(previousViewport[0], previousViewport[1],
                    previousViewport[2], previousViewport[3]);
        }
    }

    private static void restoreEnabled(int capability, boolean enabled) {
        if (capability == GL11C.GL_BLEND) {
            if (enabled) GlStateManager._enableBlend(); else GlStateManager._disableBlend();
        } else if (capability == GL11C.GL_DEPTH_TEST) {
            if (enabled) GlStateManager._enableDepthTest(); else GlStateManager._disableDepthTest();
        } else if (capability == GL11C.GL_CULL_FACE) {
            if (enabled) GlStateManager._enableCull(); else GlStateManager._disableCull();
        } else if (capability == GL11C.GL_SCISSOR_TEST) {
            if (enabled) GlStateManager._enableScissorTest(); else GlStateManager._disableScissorTest();
        }
    }

    @Override
    public void close() {
        Shader oldShader = shader;
        int oldVertexArray = vertexArray;
        shader = null;
        vertexArray = 0;
        initialized = false;
        try {
            if (oldShader != null) {
                oldShader.delete();
            }
        } finally {
            if (oldVertexArray != 0) {
                GL30C.glDeleteVertexArrays(oldVertexArray);
            }
        }
    }
}
