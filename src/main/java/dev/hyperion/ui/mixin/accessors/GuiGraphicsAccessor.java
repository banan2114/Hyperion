package dev.hyperion.ui.mixin.accessors;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Доступ к приватному bufferSource GuiGraphics для батчинга
 * (подмена буфера на время отрисовки HUD).
 */
@Mixin(GuiGraphics.class)
public interface GuiGraphicsAccessor {

    @Accessor("bufferSource")
    MultiBufferSource.BufferSource getBufferSource();

    @Accessor("bufferSource")
    @Mutable
    void setBufferSource(MultiBufferSource.BufferSource bufferSource);
}
