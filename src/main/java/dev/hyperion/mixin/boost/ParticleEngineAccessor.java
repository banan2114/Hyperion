package dev.hyperion.mixin.boost;

import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;
import java.util.Queue;

/**
 * Boost: доступ к приватным коллекциям частиц для подсчёта их числа.
 */
@Mixin(ParticleEngine.class)
public interface ParticleEngineAccessor {

    @Accessor("particles")
    Map<?, ?> getParticles();

    @Accessor("particlesToAdd")
    Queue<?> getParticlesToAdd();
}
