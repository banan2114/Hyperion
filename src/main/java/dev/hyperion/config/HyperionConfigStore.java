package dev.hyperion.config;

import dev.hyperion.Hyperion;
import dev.hyperion.config.HyperionConfig;
import net.caffeinemc.mods.sodium.client.gui.options.storage.OptionStorage;

public class HyperionConfigStore implements OptionStorage<HyperionConfig> {
    private final HyperionConfig config;

    public HyperionConfigStore() {
        config = Hyperion.config;
    }

    @Override
    public HyperionConfig getData() {
        return config;
    }

    @Override
    public void save() {
        config.save();
    }
}
