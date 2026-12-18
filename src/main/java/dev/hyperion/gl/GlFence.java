package dev.hyperion.gl;

import static org.lwjgl.opengl.GL32.*;

public class GlFence extends TrackedObject {
    private final long fence;
    private boolean signaled;

    public GlFence() {
        this.fence = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
    }

    public boolean signaled() {
        this.assertNotFreed();
        if (!this.signaled) {
            int ret = glClientWaitSync(this.fence, 0, 0);
            if (ret == GL_ALREADY_SIGNALED || ret == GL_CONDITION_SATISFIED) {
                this.signaled = true;
            } else if (ret != GL_TIMEOUT_EXPIRED) {
                throw new IllegalStateException("Poll for fence failed, ret: " + ret + " glError: " + glGetError());
            }
        }
        return this.signaled;
    }

    /** Wait only for this fence, flushing GL commands but not finishing the whole pipeline. */
    public void await() {
        this.assertNotFreed();
        if (this.signaled) {
            return;
        }
        int ret = glClientWaitSync(this.fence, GL_SYNC_FLUSH_COMMANDS_BIT, GL_TIMEOUT_IGNORED);
        if (ret == GL_ALREADY_SIGNALED || ret == GL_CONDITION_SATISFIED) {
            this.signaled = true;
        } else if (ret == GL_TIMEOUT_EXPIRED) {
            throw new IllegalStateException("Timed out waiting for an upload fence");
        } else {
            throw new IllegalStateException("Wait for fence failed, ret: " + ret + " glError: " + glGetError());
        }
    }

    @Override
    public void free() {
        super.free0();
        glDeleteSync(this.fence);
    }
}
