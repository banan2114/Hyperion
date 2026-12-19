package dev.hyperion.mixin.minecraft;

import dev.hyperion.Hyperion;
import dev.hyperion.sodiumCompat.IrisCheck;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MixinIrisShaderToggle {

    @Unique
    private long hyperion$lastIrisReload;

    @Inject(method = "tick", at = @At("HEAD"))
    private void hyperion$detectIrisToggle(CallbackInfo ci) {
        Minecraft self = (Minecraft) (Object) this;
        if (self.level == null) {
            return; // только в мире (SectionManager уже создан к этому моменту)
        }
        if (!Hyperion.IS_COMPATIBLE || Hyperion.FORCE_DISABLE) {
            return;
        }
        boolean allowedNow = IrisCheck.isGpuRendererAllowed();
        if (allowedNow == Hyperion.IS_ENABLED) {
            return; // состояние пайплайна совпадает с Iris — всё ок
        }
        long now = System.currentTimeMillis();
        if (now - hyperion$lastIrisReload < 2000L) {
            return;
        }
        hyperion$lastIrisReload = now;
        Hyperion.LOGGER.info("Iris: состояние шейдеров изменилось ({}) — пересборка террейн-пайплайна{}",
                allowedNow ? "выключены" : "включены",
                allowedNow ? ", Hyperion GPU-рендер включается" : ", Hyperion отступает (boost работает всегда)");
        self.levelRenderer.allChanged();
    }
}
