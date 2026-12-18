package dev.hyperion.mixin.boost;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.hyperion.Hyperion;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Boost для частиц:
 * <ul>
 *   <li>бюджет + отсечение дальних при спавне (главная причина просадок
 *       на фермах, в дождь и при взрывах);</li>
 *   <li>не рисовать частицы, оказавшиеся за плоскостью камеры
 *       (за спиной при любом FOV их не видно).</li>
 * </ul>
 */
@Mixin(ParticleEngine.class)
public class ParticleEngineMixin {

    @Inject(method = "add(Lnet/minecraft/client/particle/Particle;)V", at = @At("HEAD"), cancellable = true)
    private void hyperion$budgetAndDistance(Particle particle, CallbackInfo ci) {
        var boost = Hyperion.config.boost;
        if (!boost.enabled) {
            return;
        }

        // 1) Дальность: частицы дальше particle_distance от камеры не добавляем.
        if (boost.particle_distance > 0) {
            Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
            Vec3 camPos = camera.getPosition();
            ParticleAccessor pos = (ParticleAccessor) (Object) particle;
            double dx = pos.getX() - camPos.x;
            double dy = pos.getY() - camPos.y;
            double dz = pos.getZ() - camPos.z;
            double max = boost.particle_distance;
            if (dx * dx + dy * dy + dz * dz > max * max) {
                ci.cancel();
                return;
            }
        }

        // 2) Бюджет: суммарное число живых частиц (Map<ChunkPos, Queue<Particle>>)
        //    плюс очередь ещё не добавленных.
        if (boost.max_particles > 0) {
            ParticleEngineAccessor engine = (ParticleEngineAccessor) (Object) this;
            int live = engine.getParticlesToAdd().size();
            for (Object queue : engine.getParticles().values()) {
                if (queue instanceof java.util.Queue<?> q) {
                    live += q.size();
                }
            }
            if (live >= boost.max_particles) {
                ci.cancel();
            }
        }
    }

    /**
     * Рендер: единственная точка вызова Particle.render внутри ParticleEngine.render
     * (проверено по байткоду 1.21.1 — ровно один вызов). Частица за спиной камеры
     * пропускается. dot &lt; -1 = уверенно за плоскостью (плоскость перпендикулярна
     * взгляду в точке камеры; при FOV &lt; 180° за ней не видно ничего).
     */
    @Redirect(
            method = "render(Lnet/minecraft/client/renderer/LightTexture;Lnet/minecraft/client/Camera;F)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/particle/Particle;render(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/client/Camera;F)V"
            )
    )
    private void hyperion$cullBehindCamera(Particle particle, VertexConsumer vertexConsumer, Camera camera, float partialTick) {
        var boost = Hyperion.config.boost;
        if (boost.enabled && boost.cull_particles_behind_camera) {
            Vec3 camPos = camera.getPosition();
            Vector3f look = camera.getLookVector(); // мировое направление взгляда
            ParticleAccessor pos = (ParticleAccessor) (Object) particle;
            double dx = pos.getX() - camPos.x;
            double dy = pos.getY() - camPos.y;
            double dz = pos.getZ() - camPos.z;
            double dot = dx * look.x + dy * look.y + dz * look.z;
            if (dot < -1.0) {
                return; // за спиной — не рисуем
            }
        }
        particle.render(vertexConsumer, camera, partialTick);
    }
}
