package dev.hyperion.ui;

/** Pure compatibility policy for deciding whether Hyperion FastUI mixins may load. */
public final class FastUiCompatibility {
    private FastUiCompatibility() {
    }

    /**
     * FastUI requires Sodium, is mutually exclusive with ImmediatelyFast, and
     * currently has no supported Iris integration. Keep Sodium+Iris running by
     * disabling FastUI before any of its Iris reflection or mixins are loaded.
     */
    public static boolean shouldApply(boolean sodiumLoaded, boolean irisLoaded,
                                      boolean immediatelyFastLoaded, boolean fastUiEnabled) {
        return sodiumLoaded && !irisLoaded && !immediatelyFastLoaded && fastUiEnabled;
    }
}
