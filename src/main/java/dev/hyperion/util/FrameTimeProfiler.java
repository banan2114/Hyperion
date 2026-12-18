package dev.hyperion.util;

import com.mojang.authlib.minecraft.client.MinecraftClient;
import net.minecraft.client.Minecraft;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

import java.nio.IntBuffer;

import static org.lwjgl.opengl.GL15.glDeleteQueries;

public class FrameTimeProfiler {
    private int startQuery;
    private int endQuery;
    private boolean queriesCreated;
    private boolean queryStarted;
    private boolean queryCompleted;

    private final long[] samples;
    private int index = 0;
    private int count = 0;
    private long total = 0;

    public FrameTimeProfiler(int size) {
        samples = new long[size];
    }

    private void ensureQueries() {
        if (queriesCreated) {
            return;
        }
        startQuery = GL15.glGenQueries();
        endQuery = GL15.glGenQueries();
        queriesCreated = true;
    }

    private void addSample(long timeNs) {
        total -= samples[index];
        samples[index] = timeNs;
        total += timeNs;

        index = (index + 1) % samples.length;
        if (count < samples.length) {
            count++;
        }
    }

    public double getAverageMs() {
        pollResults();
        return count == 0 ? 0 : (total / count) / 1_000_000.0;
    }

    public void pollResults() {
        if (!queriesCreated || !queryCompleted) {
            return;
        }
        // GL_QUERY_RESULT can block until the GPU reaches the timestamp. Debug
        // info is allowed to skip this sample until both queries are ready.
        if (GL33.glGetQueryObjecti(startQuery, GL33.GL_QUERY_RESULT_AVAILABLE) == 0
                || GL33.glGetQueryObjecti(endQuery, GL33.GL_QUERY_RESULT_AVAILABLE) == 0) {
            return;
        }
        long t0 = GL33.glGetQueryObjectui64(startQuery, GL33.GL_QUERY_RESULT);
        long t1 = GL33.glGetQueryObjectui64(endQuery, GL33.GL_QUERY_RESULT);
        addSample(t1 - t0);
        queryCompleted = false;
    }

    public void startQuery() {
        queryStarted = false;
        queryCompleted = false;
        if (!Minecraft.getInstance().getDebugOverlay().showDebugScreen())
            return;
        if (!queriesCreated) {
            ensureQueries();
        } else {
            glDeleteQueries(startQuery);
            glDeleteQueries(endQuery);
            endQuery = GL15.glGenQueries();
            startQuery = GL15.glGenQueries();
        }
        GL33.glQueryCounter(startQuery, GL33.GL_TIMESTAMP);
        queryStarted = true;
    }

    public void endQuery() {
        if (!queriesCreated || !queryStarted
                || !Minecraft.getInstance().getDebugOverlay().showDebugScreen())
            return;
        GL33.glQueryCounter(endQuery, GL33.GL_TIMESTAMP);
        queryCompleted = true;
        queryStarted = false;
    }

    public void delete() {
        if (!queriesCreated) {
            return;
        }
        glDeleteQueries(startQuery);
        glDeleteQueries(endQuery);
        startQuery = 0;
        endQuery = 0;
        queriesCreated = false;
        queryStarted = false;
        queryCompleted = false;
    }
}