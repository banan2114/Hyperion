package dev.hyperion.exit;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Экран ожидания сохранения (порт FastQuit): показывается, пока мир
 * дописывается в фоне, если пользователь отменил ожидание или загружает
 * другой мир одновременно.
 */
public class WaitingScreen extends GenericMessageScreen {

    private final CallbackInfo callbackInfo;

    public WaitingScreen(Component text, @Nullable CallbackInfo callbackInfo) {
        super(text);
        if (callbackInfo != null && !callbackInfo.isCancellable()) {
            FastQuit.warn("CallbackInfo для \"" + callbackInfo.getId() + "\" не отменяем — игнорирую.");
            callbackInfo = null;
        }
        this.callbackInfo = callbackInfo;
    }

    @Override
    protected void init() {
        super.init();
        if (this.callbackInfo != null) {
            this.addRenderableWidget(Button.builder(Component.literal("Назад"), button -> this.onClose())
                    .bounds(this.width - 100 - 5, this.height - 20 - 5, 100, 20)
                    .build());
        }
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return this.callbackInfo != null;
    }

    @Override
    public void onClose() {
        super.onClose();
        if (this.callbackInfo != null) {
            this.callbackInfo.cancel();
        }
    }
}
