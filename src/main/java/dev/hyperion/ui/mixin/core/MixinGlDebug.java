package dev.hyperion.ui.mixin.core;

import com.mojang.blaze3d.platform.GlDebug;
import dev.hyperion.Hyperion;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Порт ImmediatelyFast: опциональный вывод GL-ошибок со стек-трейсом
 * (fast_ui_debug_gl_errors в конфиге).
 */
@Mixin(GlDebug.class)
public abstract class MixinGlDebug {

    @Unique
    private static long hyperion$lastTime;

    @ModifyVariable(method = "enableDebugCallback(IZ)V", at = @At("HEAD"), index = 1, argsOnly = true)
    private static boolean enableSyncDebug(final boolean sync) {
        return sync || Hyperion.config.fast_ui_debug_gl_errors;
    }

    @Redirect(method = "printDebugLog", at = @At(value = "INVOKE", target = "Lorg/slf4j/Logger;info(Ljava/lang/String;Ljava/lang/Object;)V", remap = false))
    private static void appendStackTrace(final Logger instance, final String message, final Object argument) {
        if (Hyperion.config.fast_ui_debug_gl_errors && System.currentTimeMillis() - hyperion$lastTime > 1000) {
            hyperion$lastTime = System.currentTimeMillis();
            instance.info(message, argument, new Exception());
        } else {
            instance.info(message, argument);
        }
    }
}
