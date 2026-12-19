package dev.hyperion.renderers;

import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL12C;
import org.lwjgl.opengl.GL45;
import org.lwjgl.opengl.GL45C;

import static org.lwjgl.opengl.GL11C.GL_LINEAR;
import static org.lwjgl.opengl.GL11C.GL_NEAREST;
import static org.lwjgl.opengl.GL11C.GL_NEAREST_MIPMAP_LINEAR;
import static org.lwjgl.opengl.GL33.glGenSamplers;

/** Owns the block and light samplers shared by the terrain raster passes. */
final class TerrainSampler {
    private static final int BLOCK_UNIT = 0;
    private static final int LIGHT_UNIT = 1;

    private final int blockSampler = glGenSamplers();
    private final int lightSampler = glGenSamplers();

    TerrainSampler() {
        GL45C.glSamplerParameteri(blockSampler, GL45C.GL_TEXTURE_MIN_FILTER, GL_NEAREST_MIPMAP_LINEAR);
        GL45C.glSamplerParameteri(blockSampler, GL45C.GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        GL45C.glSamplerParameteri(blockSampler, GL45C.GL_TEXTURE_MIN_LOD, 0);
        GL45C.glSamplerParameteri(blockSampler, GL45C.GL_TEXTURE_MAX_LOD, 4);

        GL45C.glSamplerParameteri(lightSampler, GL11C.GL_TEXTURE_WRAP_T, GL12C.GL_CLAMP_TO_EDGE);
        GL45C.glSamplerParameteri(lightSampler, GL11C.GL_TEXTURE_WRAP_S, GL12C.GL_CLAMP_TO_EDGE);
        GL45C.glSamplerParameteri(lightSampler, GL45C.GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        GL45C.glSamplerParameteri(lightSampler, GL45C.GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    }

    void bind(int blockId, int lightId) {
        GL45C.glBindSampler(BLOCK_UNIT, blockSampler);
        GL45C.glBindSampler(LIGHT_UNIT, lightSampler);
        GL45C.glBindTextureUnit(BLOCK_UNIT, blockId);
        GL45C.glBindTextureUnit(LIGHT_UNIT, lightId);
    }

    void unbind() {
        GL45C.glBindSampler(BLOCK_UNIT, 0);
        GL45C.glBindSampler(LIGHT_UNIT, 0);
    }

    void delete() {
        GL45.glDeleteSamplers(blockSampler);
        GL45.glDeleteSamplers(lightSampler);
    }
}
