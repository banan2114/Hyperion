package dev.hyperion.profiler;

import net.fabricmc.api.ClientModInitializer;

/** Registers the client-side profiler commands when the client mod is initialized. */
public final class HyperionProfilerClientEntrypoint implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        HyperionProfilerCommands.register();
    }
}
