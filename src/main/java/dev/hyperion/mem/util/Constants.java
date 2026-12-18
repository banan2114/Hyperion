package dev.hyperion.mem.util;

import dev.hyperion.mem.IPlatformHooks;
import dev.hyperion.mem.PlatformHooks;

/**
 * Платформенные хуки (порт из FerriteCore, MIT, malte0811): вычисляют
 * runtime-имена приватных полей ванили через Fabric MappingResolver —
 * работает и в dev-окружении (mojmap), и в продакшене (intermediary).
 */
public final class Constants {

    public static final IPlatformHooks PLATFORM_HOOKS = new PlatformHooks();

    private Constants() {
    }
}
