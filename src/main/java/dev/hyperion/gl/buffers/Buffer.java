package dev.hyperion.gl.buffers;

import dev.hyperion.gl.IResource;

public interface Buffer extends IResource {
    int getId();
    long getSize();
}
