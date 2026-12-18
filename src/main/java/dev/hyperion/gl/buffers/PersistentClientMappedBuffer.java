package dev.hyperion.gl.buffers;


import dev.hyperion.gl.GlObject;

import static org.lwjgl.opengl.ARBDirectStateAccess.*;
import static org.lwjgl.opengl.GL30C.*;
import static org.lwjgl.opengl.GL44.GL_CLIENT_STORAGE_BIT;
import static org.lwjgl.opengl.GL44.GL_MAP_PERSISTENT_BIT;
import static org.lwjgl.opengl.NVShaderBufferLoad.*;

public class PersistentClientMappedBuffer extends GlObject implements IClientMappedBuffer {
    public final long addr;
    public final long size;

    public PersistentClientMappedBuffer(long size) {
        this(size, false);
    }

    public PersistentClientMappedBuffer(long size, boolean readable) {
        super(glCreateBuffers());
        this.size = size;
        int access = GL_MAP_WRITE_BIT | (readable ? GL_MAP_READ_BIT : 0);
        glNamedBufferStorage(id, size, GL_MAP_PERSISTENT_BIT | GL_CLIENT_STORAGE_BIT | access);
        addr = nglMapNamedBufferRange(id, 0, size,
                GL_MAP_PERSISTENT_BIT | GL_MAP_UNSYNCHRONIZED_BIT | GL_MAP_FLUSH_EXPLICIT_BIT | access);
        if (addr == 0) {
            glDeleteBuffers(id);
            super.free0();
            throw new IllegalStateException("Could not map client buffer");
        }
    }

    @Override
    public long clientAddress() {
        return addr;
    }

    @Override
    public void delete() {
        if (isFreed()) {
            return;
        }
        super.free0();
        glUnmapNamedBuffer(id);
        glDeleteBuffers(id);
    }

    @Override
    public void free() {
        this.delete();
    }

    @Override
    public long getSize() {
        return size;
    }
}
