package dev.hyperion.iris;

import dev.hyperion.iris.convert.MeshBodyBuilder;

import java.util.List;

/** CONTRACT (owner: converter agent C). See docs/IRIS_CONTRACTS.md section C. */
public final class MeshShaderConverter {
    public record Result(String body, String fragment, List<String> extensions, int outputSlots) {}

    public static synchronized Result convert(String irisPatchedVertex, String irisPatchedFragment) throws UnsupportedPackException {
        if (irisPatchedVertex == null) throw new UnsupportedPackException("no vertex shader");
        if (irisPatchedFragment == null) throw new UnsupportedPackException("no fragment shader");
        try {
            return MeshBodyBuilder.build(irisPatchedVertex, irisPatchedFragment, reassociateMatrices());
        } catch (UnsupportedPackException e) {
            throw e;
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            throw new UnsupportedPackException("mesh shader conversion failed: " + e, e);
        }
    }

    private static boolean reassociateMatrices() {
        return false;
    }

    private MeshShaderConverter() {}
}
