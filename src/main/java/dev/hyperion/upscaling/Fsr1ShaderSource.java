package dev.hyperion.upscaling;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Loads the bundled AMD headers without relying on a shader include extension. */
public final class Fsr1ShaderSource {
    private static final String RESOURCE_ROOT = "/assets/hyperion/shaders/upscaling/";

    private Fsr1ShaderSource() {
    }

    public static String vertex() {
        return read("fullscreen.vert");
    }

    public static String fragment() {
        String source = read("easu.frag")
                .replace("// FFX_A_HEADER", read("ffx_a.h"))
                .replace("// FFX_FSR1_HEADER", read("ffx_fsr1.h"));
        if (source.contains("// FFX_A_HEADER") || source.contains("// FFX_FSR1_HEADER")) {
            throw new IllegalStateException("Incomplete FSR1 shader source");
        }
        return source;
    }

    private static String read(String name) {
        String path = RESOURCE_ROOT + name;
        try (InputStream stream = Fsr1ShaderSource.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Missing FSR1 shader resource: " + path);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Could not read FSR1 shader resource: " + path, e);
        }
    }
}
