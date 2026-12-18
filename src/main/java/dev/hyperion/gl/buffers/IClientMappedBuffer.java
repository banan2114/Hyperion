package dev.hyperion.gl.buffers;

public interface IClientMappedBuffer extends Buffer {
    long clientAddress();
}
