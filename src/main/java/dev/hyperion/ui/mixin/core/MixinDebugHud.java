package dev.hyperion.ui.mixin.core;

import net.minecraft.client.gui.components.DebugScreenOverlay;
import dev.hyperion.Hyperion;
import dev.hyperion.ui.FastUi;
import dev.hyperion.ui.core.BufferAllocatorPool;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Порт ImmediatelyFast: статистика пула буферов в отладочном экране (F3).
 */
@Mixin(value = DebugScreenOverlay.class, priority = 9999)
public abstract class MixinDebugHud {

    @Inject(method = "getSystemInformation", at = @At("RETURN"))
    private void appendAllocationInfo(final CallbackInfoReturnable<List<String>> cir) {
        cir.getReturnValue().add("");
        cir.getReturnValue().add("Hyperion FastUI " + Hyperion.MOD_VERSION);
        cir.getReturnValue().add("Buffer Pool: " + BufferAllocatorPool.getSize());
    }
}
