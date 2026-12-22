package dev.hyperion.config;

/**
 * Selected world-render upscaling mode. FSR1 is the spatial EASU filter;
 * FSR2 is AMD's temporal upscaler (falls back to FSR1, then native, on
 * failure). OFF renders at native resolution.
 */
public enum UpscalingMode {
    OFF,
    FSR1,
    FSR2
}
