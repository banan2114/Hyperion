package dev.hyperion.exit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

/**
 * Аннотация-маркер: метод становится synchronized в
 * {@link dev.hyperion.HyperionMixinPlugin#postApply} (порт логики
 * FastQuitMixinConfigPlugin, MIT). Нужна для потокобезопасного доступа к
 * сессии сохранения между главным потоком и фоновым серверным.
 */
@Target(ElementType.METHOD)
public @interface Synchronized {
}
