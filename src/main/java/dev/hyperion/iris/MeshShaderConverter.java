package dev.hyperion.iris;

import dev.hyperion.iris.convert.MeshBodyBuilder;

import java.util.List;

/** CONTRACT (owner: converter agent C). See docs/IRIS_CONTRACTS.md section C. */
public final class MeshShaderConverter {
    /**
     * @param body       converted pack vertex code: NO #version, NO #extension lines. Declares nvd_in_*, nvd_attr_*, iris_VertexID,
     *                   iris_vs_Position, iris_vs_PointSize, the per-vertex mesh output arrays, and defines
     *                   iris_vertMain(), nvd_assignAttributes(), nvd_copyOut(uint slot).
     * @param fragment   the pack fragment shader, with any renames applied consistently (otherwise unchanged).
     * @param extensions pack #extension lines (full lines) to put in the mesh header.
     * @param outputSlots number of vec4 output slots used per vertex (for mesh memory budgeting).
     */
    public record Result(String body, String fragment, List<String> extensions, int outputSlots) {}

    /**
     * Converts Iris's Sodium-patched vertex shader into the mesh-shader body described by the contract.
     * Synchronized (glsl-transformer's build-session state is not designed for concurrent use). Never throws anything but {@link UnsupportedPackException}
     * (any parser / transformer failure, or a missing glsl-transformer at runtime, is wrapped).
     *
     * @param irisPatchedVertex Iris-patched (Sodium-transformed) VS; @param irisPatchedFragment Iris-patched FS.
     */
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

    /**
     * Matrix reassociation is an optimization, not part of the translation contract.
     * Keep the Iris expression order so precise/invariant packs retain their semantics.
     */
    private static boolean reassociateMatrices() {
        return false;
    }

    private MeshShaderConverter() {}
}
