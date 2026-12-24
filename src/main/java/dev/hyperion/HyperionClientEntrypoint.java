package dev.hyperion;

import dev.hyperion.screenshot.HiresScreenshot;
import net.fabricmc.api.ClientModInitializer;

/** Client entrypoint for small client-only registrations (hi-res screenshot keybind). */
public final class HyperionClientEntrypoint implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        HiresScreenshot.registerKeybind();
    }
}
