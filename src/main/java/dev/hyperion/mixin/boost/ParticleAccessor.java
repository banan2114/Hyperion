package dev.hyperion.mixin.boost;

import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Boost: доступ к координатам частицы (protected x/y/z) —
 * нужен для отсечения дальних частиц при спавне.
 */
@Mixin(Particle.class)
public interface ParticleAccessor {

    @Accessor("x")
    double getX();

    @Accessor("y")
    double getY();

    @Accessor("z")
    double getZ();
}
