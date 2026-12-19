package dev.hyperion.gl.buffers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.lwjgl.opengl.GL30C.GL_MAP_FLUSH_EXPLICIT_BIT;
import static org.lwjgl.opengl.GL30C.GL_MAP_READ_BIT;
import static org.lwjgl.opengl.GL30C.GL_MAP_UNSYNCHRONIZED_BIT;
import static org.lwjgl.opengl.GL30C.GL_MAP_WRITE_BIT;
import static org.lwjgl.opengl.GL44.GL_MAP_PERSISTENT_BIT;

class PersistentClientMappedBufferTest {
    @Test
    void readableMappingUsesValidAccessFlags() {
        int flags = PersistentClientMappedBuffer.mapFlags(true);

        assertTrue((flags & GL_MAP_READ_BIT) != 0);
        assertTrue((flags & GL_MAP_WRITE_BIT) != 0);
        assertTrue((flags & GL_MAP_PERSISTENT_BIT) != 0);
        assertTrue((flags & GL_MAP_FLUSH_EXPLICIT_BIT) != 0);
        assertEquals(0, flags & GL_MAP_UNSYNCHRONIZED_BIT);
    }

    @Test
    void uploadMappingKeepsUnsynchronizedFlag() {
        int flags = PersistentClientMappedBuffer.mapFlags(false);

        assertEquals(0, flags & GL_MAP_READ_BIT);
        assertTrue((flags & GL_MAP_WRITE_BIT) != 0);
        assertTrue((flags & GL_MAP_UNSYNCHRONIZED_BIT) != 0);
    }
}
