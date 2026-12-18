package net.caffeinemc.mods.lithium.fabric;

import net.caffeinemc.mods.lithium.common.LithiumMod;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;

public class LithiumFabricMod implements ModInitializer {

    @Override
    public void onInitialize() {
        // Lithium is source-integrated into Hyperion rather than shipped as a
        // separate mod. Read its pinned version from Hyperion's metadata.
        ModContainer mod = FabricLoader.getInstance()
                .getModContainer("hyperion")
                .orElseThrow(NullPointerException::new);

        String lithiumVersion = mod.getMetadata().getCustomValue("lithium:version").getAsString();
        LithiumMod.onInitialization(lithiumVersion);
    }
}
