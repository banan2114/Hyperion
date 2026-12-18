package dev.hyperion.ui.core;

import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceList;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import dev.hyperion.ui.FastUi;

/**
 * Порт ImmediatelyFast: пул ByteBufferBuilder — переиспользование буферов
 * между кадрами вместо аллокаций.
 */
public class BufferAllocatorPool {

    private static final ReferenceList<Entry> FREE = new ReferenceArrayList<>();
    private static final ReferenceList<Entry> IN_USE = new ReferenceArrayList<>();
    private static final Reference2ObjectMap<ByteBufferBuilder, Entry> BUFFER_ALLOCATOR_MAPPING = new Reference2ObjectOpenHashMap<>();

    private BufferAllocatorPool() {
    }

    public static ByteBufferBuilder borrowBufferAllocator() {
        RenderSystem.assertOnRenderThread();
        Entry entry;
        if (FREE.isEmpty()) {
            entry = new Entry(new ByteBufferBuilder(256));
        } else {
            entry = FREE.removeFirst();
            if (entry.bufferAllocator.pointer == 0L) { // буфер закрыт, пока был в пуле
                BUFFER_ALLOCATOR_MAPPING.remove(entry.bufferAllocator);
                entry = new Entry(new ByteBufferBuilder(256));
            }
        }
        IN_USE.add(entry);
        BUFFER_ALLOCATOR_MAPPING.put(entry.bufferAllocator, entry);
        entry.onBorrow();
        return entry.bufferAllocator;
    }

    public static void returnBufferAllocatorSafe(final ByteBufferBuilder bufferAllocator) {
        RenderSystem.assertOnRenderThread();
        final Entry entry = BUFFER_ALLOCATOR_MAPPING.get(bufferAllocator);
        if (!IN_USE.remove(entry)) {
            return;
        }
        entry.onReturn();
        FREE.addFirst(entry);
    }

    public static int getSize() {
        return FREE.size() + IN_USE.size();
    }

    public static void onEndFrame() {
        if (!IN_USE.isEmpty()) {
            // Возвращаем всё, что не было освобождено 2 кадра подряд
            IN_USE.removeIf(entry -> {
                if (entry.inUseOverMultipleFrames) {
                    FastUi.LOGGER.warn("!!! Возможная утечка памяти: ByteBufferBuilder не вернулся в пул. Это не баг Hyperion.");
                    FastUi.LOGGER.warn("Trace аллокации:");
                    if (entry.allocationStackTrace != null) {
                        for (StackTraceElement element : entry.allocationStackTrace) {
                            FastUi.LOGGER.warn("\tat {}", element.toString());
                        }
                    } else {
                        FastUi.LOGGER.warn("\t<нет trace. Включите detailed-режим в конфиге>");
                    }
                    return true;
                }
                return false;
            });

            for (Entry entry : IN_USE) {
                entry.inUseOverMultipleFrames = true;
            }
        }

        FREE.removeIf(entry -> {
            if (entry.shouldBeClosed()) {
                entry.bufferAllocator.close();
                BUFFER_ALLOCATOR_MAPPING.remove(entry.bufferAllocator);
                return true;
            }
            return false;
        });
    }

    private static class Entry {

        private final ByteBufferBuilder bufferAllocator;
        private long lastAccessTime;
        private boolean inUseOverMultipleFrames;
        private StackTraceElement[] allocationStackTrace;

        public Entry(final ByteBufferBuilder bufferAllocator) {
            this.bufferAllocator = bufferAllocator;
            this.lastAccessTime = System.currentTimeMillis();
        }

        public boolean shouldBeClosed() {
            return System.currentTimeMillis() - this.lastAccessTime > 60 * 1000;
        }

        public void onBorrow() {
            this.lastAccessTime = System.currentTimeMillis();
        }

        public void onReturn() {
            this.bufferAllocator.clear();
            this.inUseOverMultipleFrames = false;
            this.allocationStackTrace = null;
        }
    }
}
