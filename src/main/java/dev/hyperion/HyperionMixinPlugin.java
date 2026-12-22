package dev.hyperion;

import dev.hyperion.exit.Synchronized;
import dev.hyperion.mem.util.Constants;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.util.Annotations;

import java.util.List;
import java.util.Set;

public class HyperionMixinPlugin implements IMixinConfigPlugin {

    private static final String FAST_MAP_MIXIN = "dev.hyperion.mem.mixin.fastmap.FastMapStateHolderMixin";
    private static final String LEVEL_STORAGE_ACCESS_MIXIN = "dev.hyperion.exit.mixin.LevelStorageAccessMixin";
    private static boolean irisFastUiWarningLogged;
    private static boolean climateCacheDisabledLogged;
    private static boolean shiftNoiseCacheDisabledLogged;

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        // The dedicated server must never resolve client renderer classes, even
        // if a third-party mixin config lists them in the common section.
        if (isServer() && (mixinClassName.startsWith("dev.hyperion.exit.")
                || mixinClassName.startsWith("dev.hyperion.ui.")
                || isClientRenderingMixin(mixinClassName))) {
            return false;
        }
        // Sodium is an optional client dependency now. Keep the common
        // memory/worldgen/loading ports usable without it, but do not resolve
        // Sodium renderer targets when it is absent.
        if (isClientRenderingMixin(mixinClassName)
                && !FabricLoader.getInstance().isModLoaded("sodium")) {
            return false;
        }
        if (mixinClassName.startsWith("dev.hyperion.mem.")) {
            return !FabricLoader.getInstance().isModLoaded("ferritecore");
        }
        if (mixinClassName.startsWith("dev.hyperion.exit.")) {
            return !FabricLoader.getInstance().isModLoaded("fastquit");
        }
        if (mixinClassName.startsWith("dev.hyperion.worldgen.mixin.")) {
            // Probe-only switches for isolated exact-cache A/B; never set in production.
            if ((mixinClassName.endsWith("ClimateFindValueCacheMixin")
                    || mixinClassName.endsWith("ClimateSamplerCacheMixin"))
                    && Boolean.getBoolean("hyperion.worldgen.probe")
                    && Boolean.getBoolean("hyperion.worldgen.probe.disableClimateCache")) {
                if (!climateCacheDisabledLogged) {
                    climateCacheDisabledLogged = true;
                    org.slf4j.LoggerFactory.getLogger(HyperionMixinPlugin.class)
                            .info("HYPERION_WORLDGEN_CLIMATE_CACHE_DISABLED");
                }
                return false;
            }
            if ((mixinClassName.endsWith("DensityShiftACacheMixin")
                    || mixinClassName.endsWith("DensityShiftBCacheMixin"))
                    && Boolean.getBoolean("hyperion.worldgen.probe")
                    && Boolean.getBoolean("hyperion.worldgen.probe.disableShiftNoiseCache")) {
                if (!shiftNoiseCacheDisabledLogged) {
                    shiftNoiseCacheDisabledLogged = true;
                    org.slf4j.LoggerFactory.getLogger(HyperionMixinPlugin.class)
                            .info("HYPERION_WORLDGEN_SHIFT_NOISE_CACHE_DISABLED");
                }
                return false;
            }
            // Probe-only switch for isolated material fast-path A/B; never set in production.
            if (mixinClassName.endsWith("MaterialRuleListMixin")
                    && Boolean.getBoolean("hyperion.worldgen.probe")
                    && Boolean.getBoolean("hyperion.worldgen.probe.disableMaterialFastPath")) {
                org.slf4j.LoggerFactory.getLogger(HyperionMixinPlugin.class)
                        .info("HYPERION_WORLDGEN_MATERIAL_FAST_PATH_DISABLED");
                return false;
            }
            if (mixinClassName.endsWith("NoiseSettingsApproximationMixin")) {
                boolean probe = Boolean.getBoolean("hyperion.worldgen.probe");
                boolean disabled = Boolean.getBoolean("hyperion.worldgen.disableNoiseGridApproximation")
                        || (probe && Boolean.getBoolean("hyperion.worldgen.probe.disableNoiseGridApproximation"));
                // Probe arms remain isolated: only the explicit approximation arm opts in.
                // Normal server/client runs use the approximation unless explicitly disabled.
                boolean enabled = !disabled && (!probe || Boolean.getBoolean("hyperion.worldgen.approximateNoiseGrid"));
                if (!enabled) {
                    if (probe) {
                        org.slf4j.LoggerFactory.getLogger(HyperionMixinPlugin.class)
                                .info("HYPERION_WORLDGEN_NOISE_GRID_APPROXIMATION_DISABLED");
                    }
                    return false;
                }
                if (probe) {
                    org.slf4j.LoggerFactory.getLogger(HyperionMixinPlugin.class)
                            .info("HYPERION_WORLDGEN_NOISE_GRID_APPROXIMATION_ENABLED");
                }
            }
            if (FabricLoader.getInstance().isModLoaded("noisium")) {
                return false;
            }
            if (mixinClassName.endsWith("NoiseChunkInterpolationMixin")) {
                boolean probe = Boolean.getBoolean("hyperion.worldgen.probe");
                if (probe && Boolean.getBoolean("hyperion.worldgen.probe.disableInterpolationFastPath")) {
                    org.slf4j.LoggerFactory.getLogger(HyperionMixinPlugin.class)
                            .info("HYPERION_WORLDGEN_INTERPOLATION_FAST_PATH_DISABLED");
                    return false;
                }
                if (probe) {
                    org.slf4j.LoggerFactory.getLogger(HyperionMixinPlugin.class)
                            .info("HYPERION_WORLDGEN_INTERPOLATION_FAST_PATH_ENABLED");
                }
            }
            // Lithium is part of this mod, not an optional external mod. Use
            // the variant which preserves both vanilla counters and Lithium's
            // block-tracking hooks deterministically.
            if (mixinClassName.contains("Lithium")) {
                return true;
            }
            if (mixinClassName.endsWith("NoiseBasedChunkGeneratorMixin")) {
                return false;
            }
            return true;
        }
        if (mixinClassName.startsWith("dev.hyperion.mixin.loading.")) {
            return !FabricLoader.getInstance().isModLoaded("ksyxis");
        }
        if (mixinClassName.startsWith("dev.hyperion.ui.")) {
            final var loader = FabricLoader.getInstance();
            final boolean sodiumLoaded = loader.isModLoaded("sodium");
            final boolean irisLoaded = loader.isModLoaded("iris");
            final boolean immediatelyFastLoaded = loader.isModLoaded("immediatelyfast");
            final var config = Hyperion.config;
            final boolean fastUiEnabled = config != null && config.fast_ui;
            if (!dev.hyperion.ui.FastUiCompatibility.shouldApply(
                    sodiumLoaded, irisLoaded, immediatelyFastLoaded, fastUiEnabled)) {
                if (sodiumLoaded && irisLoaded && !immediatelyFastLoaded && fastUiEnabled
                        && !irisFastUiWarningLogged) {
                    Hyperion.LOGGER.warn("Iris detected: disabling Hyperion FastUI to avoid known Iris compatibility failures "
                            + "(ShadowRenderer mixin injection and ImmediateState field type). "
                            + "Sodium+Iris rendering remains enabled; FastUI can be re-enabled by removing Iris.");
                    irisFastUiWarningLogged = true;
                }
                return false;
            }
            if (mixinClassName.contains(".hud.") && !config.fast_ui_hud_batching) {
                return false;
            }
            if (mixinClassName.contains(".text.") && !config.fast_ui_fast_text_lookup) {
                return false;
            }
            if (mixinClassName.contains(".font.") && !config.fast_ui_font_atlas_resizing) {
                return false;
            }
            if (mixinClassName.contains(".map.") && !config.fast_ui_map_atlas_generation) {
                return false;
            }
            if (mixinClassName.contains(".upload.") && !config.fast_ui_fast_buffer_upload) {
                return false;
            }
            if (mixinClassName.contains(".iris.") && !FabricLoader.getInstance().isModLoaded("iris")) {
                return false;
            }
            if (mixinClassName.contains(".rei.") && !FabricLoader.getInstance().isModLoaded("roughlyenoughitems")) {
                return false;
            }
            if (mixinClassName.contains(".journeymap.") && !FabricLoader.getInstance().isModLoaded("journeymap")) {
                return false;
            }
            if (mixinClassName.contains(".xaerominimap.") && !FabricLoader.getInstance().isModLoaded("xaerominimap")) {
                return false;
            }
            if (mixinClassName.contains(".appleskin.") && !FabricLoader.getInstance().isModLoaded("appleskin")) {
                return false;
            }
            return true;
        }
        return true;
    }

    private static boolean isServer() {
        return FabricLoader.getInstance().getEnvironmentType() == EnvType.SERVER;
    }

    private static boolean isClientRenderingMixin(String mixinClassName) {
        return mixinClassName.startsWith("dev.hyperion.mixin.boost.")
                || mixinClassName.startsWith("dev.hyperion.mixin.minecraft.")
                || mixinClassName.startsWith("dev.hyperion.mixin.sodium.");
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (FAST_MAP_MIXIN.equals(mixinClassName)) {
            replaceStateHolderValuesType(targetClassName, targetClass);
        }
        if (LEVEL_STORAGE_ACCESS_MIXIN.equals(mixinClassName)) {
            makeAnnotatedMethodsSynchronized(targetClass);
        }
    }

    private static void makeAnnotatedMethodsSynchronized(ClassNode targetClass) {
        for (MethodNode method : targetClass.methods) {
            if (Annotations.getInvisible(method, Synchronized.class) != null) {
                method.access |= Opcodes.ACC_SYNCHRONIZED;
            }
        }
    }

    private static void replaceStateHolderValuesType(String targetClassName, ClassNode targetClass) {
        final String oldType = "it/unimi/dsi/fastutil/objects/Reference2ObjectArrayMap";
        final String newType = "it/unimi/dsi/fastutil/objects/Reference2ObjectMap";
        final String fieldName = Constants.PLATFORM_HOOKS.computeStateHolderValuesName();

        FieldNode valuesField = null;
        for (FieldNode field : targetClass.fields) {
            if (field.name.equals(fieldName)) {
                valuesField = field;
                break;
            }
        }
        if (valuesField == null) {
            Hyperion.LOGGER.warn("Hyperion: поле {} не найдено в {}, пропускаю перезапись типа", fieldName, targetClassName);
            return;
        }
        valuesField.desc = valuesField.desc.replace(oldType, newType);
        if (valuesField.signature != null) {
            valuesField.signature = valuesField.signature.replace(oldType, newType);
        }
        for (var method : targetClass.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof FieldInsnNode fieldInsn && fieldInsn.name.equals(fieldName)) {
                    fieldInsn.desc = fieldInsn.desc.replace(oldType, newType);
                } else if (insn.getOpcode() == Opcodes.INVOKEVIRTUAL && insn instanceof MethodInsnNode call) {
                    if (call.owner.contains(oldType)) {
                        call.owner = call.owner.replace(oldType, newType);
                        call.setOpcode(Opcodes.INVOKEINTERFACE);
                        call.itf = true;
                    }
                } else if (insn.getOpcode() == Opcodes.CHECKCAST && insn instanceof TypeInsnNode cast) {
                    cast.desc = cast.desc.replace(oldType, newType);
                }
            }
        }
    }
}
