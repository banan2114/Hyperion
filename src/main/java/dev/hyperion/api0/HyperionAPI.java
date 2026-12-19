package dev.hyperion.api0;

import dev.hyperion.Hyperion;
import dev.hyperion.HyperionWorldRenderer;
import dev.hyperion.sodiumCompat.IHyperionWorldRendererGetter;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import org.joml.Matrix4fc;
import org.joml.Matrix4x3fc;

public class HyperionAPI {
    private final String modName;
    public HyperionAPI(String modName) {
        this.modName = modName;
    }

    public void hideSection(int x, int y, int z) {
        if (Hyperion.IS_ENABLED) {
            var renderer = ((IHyperionWorldRendererGetter) SodiumWorldRenderer.instance()).getRenderer();
            if (renderer != null) {
                renderer.getSectionManager().setHideBit(x, y, z, true);
            }
        }
    }

    public void showSection(int x, int y, int z) {
        if (Hyperion.IS_ENABLED) {
            var renderer = ((IHyperionWorldRendererGetter) SodiumWorldRenderer.instance()).getRenderer();
            if (renderer != null) {
                renderer.getSectionManager().setHideBit(x, y, z, false);
            }
        }
    }

    public void setRegionTransformId(int id, int x, int y, int z) {
        if (Hyperion.IS_ENABLED) {
            var renderer = ((IHyperionWorldRendererGetter) SodiumWorldRenderer.instance()).getRenderer();
            if (renderer != null) {
                renderer.getSectionManager().getRegionManager().setRegionTransformId(x, y, z, id);
            }
        }
    }

    public void setTransformation(int id, Matrix4fc transform) {
        if (Hyperion.IS_ENABLED) {
            var renderer = ((IHyperionWorldRendererGetter) SodiumWorldRenderer.instance()).getRenderer();
            if (renderer != null) {
                renderer.setTransformation(id, transform);
            }
        }
    }

    public void setOrigin(int id, int x, int y, int z) {
        if (Hyperion.IS_ENABLED) {
            var renderer = ((IHyperionWorldRendererGetter) SodiumWorldRenderer.instance()).getRenderer();
            if (renderer != null) {
                renderer.setOrigin(id, x, y, z);
            }
        }
    }

}
