package dev.hyperion.sodiumCompat;

import it.unimi.dsi.fastutil.longs.LongArrays;
import dev.hyperion.Hyperion;
import dev.hyperion.config.TranslucencySortingLevel;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildOutput;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkMeshFormats;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.impl.CompactChunkVertex;
import net.caffeinemc.mods.sodium.client.util.NativeBuffer;
import net.minecraft.client.Minecraft;
import org.joml.Vector3i;
import org.lwjgl.system.MemoryUtil;

public class SodiumResultCompatibility {

    private static final float VERTEX_SCALE = 32.0f / ((1 << 20) - 1);

    // Build workers reuse this small scratch array instead of allocating one
    // per chunk. ThreadLocal keeps concurrent chunk builds isolated.
    private static final ThreadLocal<long[]> SRC_POINTERS = ThreadLocal.withInitial(() -> new long[7]);
    private static final ThreadLocal<long[]> SORTING_DATA = ThreadLocal.withInitial(() -> new long[256]);

    public static RepackagedSectionOutput repackage(ChunkBuildOutput result) {
        boolean useSodiumVertexFormat = Hyperion.config.use_sodium_vertex_format;
        int formatSize = useSodiumVertexFormat ? ChunkMeshFormats.COMPACT.getVertexFormat().getStride() : HyperionCompactChunkVertex.STRIDE;
        int geometryBytes = 0;
        for (var mesh : result.meshes.values()) {
            geometryBytes += mesh.getVertexData().getLength();
        }
        var output = new NativeBuffer(geometryBytes);
        var offsets = new short[8];
        var min = new Vector3i(2000);
        var max = new Vector3i(-2000);
        packageSectionGeometry(formatSize, useSodiumVertexFormat, output, offsets, result, min, max);

        {
            min.x = Math.max(min.x, 0);
            min.y = Math.max(min.y, 0);
            min.z = Math.max(min.z, 0);
            min.x = Math.min(min.x, 15);
            min.y = Math.min(min.y, 15);
            min.z = Math.min(min.z, 15);

            max.x = Math.min(max.x, 16);
            max.y = Math.min(max.y, 16);
            max.z = Math.min(max.z, 16);
            max.x = Math.max(max.x, 0);
            max.y = Math.max(max.y, 0);
            max.z = Math.max(max.z, 0);

            // max is no longer needed after calculating the size. Reuse it
            // instead of allocating a second Vector3i for every rebuild.
            max.x = max.x - min.x - 1;
            max.y = max.y - min.y - 1;
            max.z = max.z - min.z - 1;
            max.x = Math.min(15, Math.max(max.x, 0));
            max.y = Math.min(15, Math.max(max.y, 0));
            max.z = Math.min(15, Math.max(max.z, 0));
        }
        var repackagedGeometry = new RepackagedSectionOutput((geometryBytes/formatSize)/4, output, offsets, min, max);
        //HyperionGeometryReencoder.transpileGeometry(repackagedGeometry);
        return repackagedGeometry;
    }


    private static void copyQuad(long from, long too, boolean useSodiumVertexFormat) {
        // Quads are 64 bytes big using HyperionCompactChunkVertex otherwise 80
        // bytes using CompactChunkVertex. Both sizes are multiples of eight.
        long quadSize = useSodiumVertexFormat ?
                CompactChunkVertex.STRIDE * 4 :
                HyperionCompactChunkVertex.STRIDE * 4;
        MemoryUtil.memCopy(from, too, quadSize);
    }

    //Everything is /6*4 cause its in indices and we want verticies
    private static void packageSectionGeometry(int formatSize, boolean useSodiumVertexFormat, NativeBuffer output, short[] outOffsets, ChunkBuildOutput result, Vector3i min, Vector3i max) {
        int offset = 0;

        long outPtr = MemoryUtil.memAddress(output.getDirectBuffer());
        //NOTE: mutates the input translucent geometry

        var cameraPos = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();

        float cpx = (float) (cameraPos.x - (result.render.getChunkX()<<4));
        float cpy = (float) (cameraPos.y - (result.render.getChunkY()<<4));
        float cpz = (float) (cameraPos.z - (result.render.getChunkZ()<<4));

        {//Project the camera pos onto the bounding outline of the chunk (-8 -> 24 for each axis)
            float len = (float) Math.sqrt(cpx*cpx + cpy*cpy + cpz*cpz);
            cpx *= 1/len;
            cpy *= 1/len;
            cpz *= 1/len;

            //The max range of the camera can be is like 32 blocks away so just use that
            len = Math.min(len, 32);

            cpx *= len;
            cpy *= len;
            cpz *= len;
        }

        //Do translucent first
        var translucentData = result.meshes.get(DefaultTerrainRenderPasses.TRANSLUCENT);
        int[] translucentCounts = translucentData == null ? null : translucentData.getVertexCounts();
        NativeBuffer translucentBuffer = translucentData == null ? null : translucentData.getVertexData();
        long translucentPtr = translucentBuffer == null ? 0L : MemoryUtil.memAddress(translucentBuffer.getDirectBuffer());

        // If we are using sodium translucency sorting, we don't need to sort quads
        if (translucentData != null && Hyperion.config.translucency_sorting_level == TranslucencySortingLevel.SODIUM) {
            var partOffset = 0;
            MemoryUtil.memCopy(translucentPtr, outPtr, translucentBuffer.getLength());
            for (int i = 0; i < 7; i++) { // For each Facing
                var part = translucentCounts[i];

                for (int j = 0; j < part; j++) {
                    long src = outPtr + (long) partOffset * formatSize;
                    long base = src + (long) j * formatSize;

                    updateSectionBounds(min, max, base, useSodiumVertexFormat);
                }

                partOffset += part;
            }
            offset += translucentBuffer.getLength() / (formatSize * 4);

        } else if (translucentData != null) {
            int quadCount = 0;
            for (int i = 0; i < 7; i++) {
                var part = translucentCounts[i];
                quadCount += part/4;
            }
            int quadId = 0;
            long[] sortingData = SORTING_DATA.get();
            if (sortingData.length < quadCount) {
                sortingData = new long[Math.max(quadCount, sortingData.length * 2)];
                SORTING_DATA.set(sortingData);
            }
            long[] srcs = SRC_POINTERS.get();
            var partOffset = 0;
            for (int i = 0; i < 7; i++) {
                var part = translucentCounts[i];

                long src = translucentPtr + (long) partOffset * formatSize;
                srcs[i] = src;

                float cx = 0;
                float cy = 0;
                float cz = 0;
                //Update the meta bits of the model format
                for (int j = 0; j < part; j++) {
                    long base = src + (long) j * formatSize;

                    float x, y, z;
                    if (useSodiumVertexFormat) {
                        int hi = MemoryUtil.memGetInt(base);
                        int lo = MemoryUtil.memGetInt(base + 4);

                        x = scalePos((((hi >>  0) & 0x3FF) << 10) | ((lo >>  0) & 0x3FF));
                        y = scalePos((((hi >> 10) & 0x3FF) << 10) | ((lo >> 10) & 0x3FF));
                        z = scalePos((((hi >> 20) & 0x3FF) << 10) | ((lo >> 20) & 0x3FF));

                    } else {
                        x = decodePosition(MemoryUtil.memGetShort(base));
                        y = decodePosition(MemoryUtil.memGetShort(base + 2));
                        z = decodePosition(MemoryUtil.memGetShort(base + 4));
                    }
                    updateSectionBounds(min, max, x, y, z);

                    cx += x;
                    cy += y;
                    cz += z;

                    if ((j&3) == 3) {
                        //Compute the center point of the vertex
                        cx *= 1 / 4f;
                        cy *= 1 / 4f;
                        cz *= 1 / 4f;

                        //Distance to camera
                        float dx = cx-cpx;
                        float dy = cy-cpy;
                        float dz = cz-cpz;

                        float dist = dx*dx + dy*dy + dz*dz;

                        int sortDistance = (int) (dist*(1<<12));

                        //We pack the sorting data
                        long packedSortingData = (((long)sortDistance)<<32)|((((long) j>>2)<<3)|i);
                        sortingData[quadId++] = packedSortingData;

                        cx = 0;
                        cy = 0;
                        cz = 0;
                    }
                }
                partOffset += part;
            }

            if (quadId != quadCount) {
                throw new IllegalStateException();
            }

            LongArrays.radixSort(sortingData, 0, quadCount);

            for (int i = 0; i < quadCount; i++) {
                long data = sortingData[i];
                copyQuad(srcs[(int) (data&7)] + ((data>>3)&((1L<<29)-1))*4*formatSize, outPtr + ((quadCount-1)-i) * 4L * formatSize, useSodiumVertexFormat);
            }


            offset += quadCount;
        }

        outOffsets[7] = (short) offset;


        var solid  = result.meshes.get(DefaultTerrainRenderPasses.SOLID);
        var cutout = result.meshes.get(DefaultTerrainRenderPasses.CUTOUT);
        int[] solidCounts = solid == null ? null : solid.getVertexCounts();
        int[] cutoutCounts = cutout == null ? null : cutout.getVertexCounts();
        long solidPtr = solid == null ? 0L : MemoryUtil.memAddress(solid.getVertexData().getDirectBuffer());
        long cutoutPtr = cutout == null ? 0L : MemoryUtil.memAddress(cutout.getVertexData().getDirectBuffer());

        //Do all but translucent
        long solidPartOffset = 0;
        long cutoutPartOffset = 0;
        for (int i = 0; i < 7; i++) {
            int poff = offset;
            if (solid != null) {
                var part = solidCounts[i];
                long src = solidPtr + solidPartOffset * formatSize;
                long dst = outPtr + offset * 4L * formatSize;
                MemoryUtil.memCopy(src, dst, (long) part * formatSize);

                //Update the meta bits of the model format
                for (int j = 0; j < part; j++) {
                    long base = dst+ (long) j * formatSize;
                    updateSectionBounds(min, max, base, useSodiumVertexFormat);
                }

                offset += part/4;
                solidPartOffset += part;
            }
            if (cutout != null) {
                var part = cutoutCounts[i];
                long src = cutoutPtr + cutoutPartOffset * formatSize;
                long dst = outPtr + offset * 4L * formatSize;
                MemoryUtil.memCopy(src, dst, (long) part * formatSize);

                //Update the meta bits of the model format
                for (int j = 0; j < part; j++) {
                    long base = dst + (long) j * formatSize;
                    updateSectionBounds(min, max, base, useSodiumVertexFormat);
                }
                offset += part/4;
                cutoutPartOffset += part;
            }
            outOffsets[i] = (short) (offset - poff);
        }

        if (offset*4*formatSize != output.getLength()) {
            throw new IllegalStateException("Hyperion bad build result got " + offset*4*formatSize + " instead of " + output.getLength() + " at " +
                    result.render.getChunkX() + " " + result.render.getChunkY() + " " + result.render.getChunkZ());
        }
    }


    private static float decodePosition(short v) {
        return Short.toUnsignedInt(v)*(1f/2048.0f)-8.0f;
    }

    private static float scalePos(int pos) {
        return (((float)pos) * VERTEX_SCALE) - 8.0f;
    }

    private static void updateSectionBounds(Vector3i min, Vector3i max, long vertex, boolean useSodiumVertexFormat) {
        float x, y, z;

        if (useSodiumVertexFormat) {
            int hi = MemoryUtil.memGetInt(vertex);
            int lo = MemoryUtil.memGetInt(vertex + 4);

            x = scalePos((((hi >>  0) & 0x3FF) << 10) | ((lo >>  0) & 0x3FF));
            y = scalePos((((hi >> 10) & 0x3FF) << 10) | ((lo >> 10) & 0x3FF));
            z = scalePos((((hi >> 20) & 0x3FF) << 10) | ((lo >> 20) & 0x3FF));

        } else {
            x = decodePosition(MemoryUtil.memGetShort(vertex));
            y = decodePosition(MemoryUtil.memGetShort(vertex + 2));
            z = decodePosition(MemoryUtil.memGetShort(vertex + 4));
        }

        updateSectionBounds(min, max, x, y, z);
    }

    private static void updateSectionBounds(Vector3i min, Vector3i max, float x, float y, float z) {
        min.x = (int) Math.min(min.x, Math.floor(x));
        min.y = (int) Math.min(min.y, Math.floor(y));
        min.z = (int) Math.min(min.z, Math.floor(z));

        max.x = (int) Math.max(max.x, Math.ceil(x));
        max.y = (int) Math.max(max.y, Math.ceil(y));
        max.z = (int) Math.max(max.z, Math.ceil(z));
    }
}
