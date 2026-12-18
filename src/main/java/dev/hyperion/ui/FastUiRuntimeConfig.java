package dev.hyperion.ui;

import dev.hyperion.config.HyperionConfig;

/**
 * Runtime-копия флагов FastUI: может временно отключаться (например,
 * конфликтными ресурс-паками) без изменения основного конфига.
 */
public class FastUiRuntimeConfig {

    public boolean hud_batching;
    public boolean font_atlas_resizing;
    public boolean fast_buffer_upload;

    public FastUiRuntimeConfig(final HyperionConfig config) {
        this.hud_batching = config.fast_ui_hud_batching;
        this.font_atlas_resizing = config.fast_ui_font_atlas_resizing;
        this.fast_buffer_upload = config.fast_ui_fast_buffer_upload;
    }
}
