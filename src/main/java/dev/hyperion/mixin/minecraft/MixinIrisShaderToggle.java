package dev.hyperion.mixin.minecraft;

import dev.hyperion.Hyperion;
import dev.hyperion.sodiumCompat.IrisCheck;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Iris: переключение пакета шейдеров на лету, без перезахода в мир.
 *
 * <p>Состояние Iris обычно оценивается при создании RenderSectionManager
 * (захват мира / смена render distance). Если шейдеры переключили во время
 * игры, пайплайн надо пересобрать — вызываем {@code LevelRenderer.allChanged()}:
 * это тот же ванильный путь, что и при перезагрузке ресурс-паков; Sodium
 * внутри него зовёт {@code SodiumWorldRenderer.reload()}, что пересоздаёт
 * RenderSectionManager, а тот заново оценивает Iris, vertex format и
 * создаёт/уничтожает GPU-рендерер.</p>
 *
 * <p>Проверка дешёвая (чтение boolean), выполняется раз в тик и только
 * в мире; повторная перезагрузка ограничена паузой 2 секунды.</p>
 */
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
