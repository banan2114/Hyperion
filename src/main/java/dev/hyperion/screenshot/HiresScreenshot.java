package dev.hyperion.screenshot;

import com.mojang.blaze3d.platform.Window;
import dev.hyperion.Hyperion;
import dev.hyperion.overlay.InfoOverlay;
import dev.hyperion.upscaling.DrsController;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * High-resolution screenshot: on the capture frame the internal framebuffer
 * size is temporarily doubled (window framebuffer fields + gui scale, then
 * the usual {@code resizeDisplay} path), vanilla renders one frame at the
 * larger size, the frame is grabbed to {@code screenshots/hires_*.png} and
 * the original sizes are restored immediately. The OS window never resizes.
 *
 * <p>FSR upscaling is bypassed for the capture frame (the upsaler checks
 * {@link #isPendingOrCapturing()} in beginFrame) so target exchange state
 * is untouched by the size flip. Window field names are resolved by
 * candidate probing verified through the public getters, and every
 * failure path restores the saved sizes before notifying the player.</p>
 */
public final class HiresScreenshot {
    public static final int SCALE_FACTOR = 2;
    private static final int MAX_FRAMEBUFFER_DIMENSION = 16384;
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss");

    private static volatile boolean pending;
    private static volatile boolean capturing;
    private static boolean displayResized;
    private static final List<SavedField> SAVED_FIELDS = new ArrayList<>();

    public static KeyMapping KEYBIND;

    private HiresScreenshot() {
    }

    private record SavedField(Field field, Object value) {
    }

    /** True while a capture is queued or running; FSR bypasses these frames. */
    public static boolean isPendingOrCapturing() {
        return pending || capturing;
    }

    public static void registerKeybind() {
        if (KEYBIND == null) {
            KEYBIND = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                    "key.hyperion.hires_screenshot",
                    InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_F8,
                    "key.categories.hyperion"));
        }
    }

    /** Gui-render hook: drains key clicks; queues a capture only in-world with no screen open. */
    public static void poll(Minecraft mc) {
        if (KEYBIND == null) {
            return;
        }
        while (KEYBIND.consumeClick()) {
            if (!pending && !capturing && mc.player != null && mc.level != null
                    && mc.screen == null) {
                pending = true;
            }
        }
    }

    /** GameRenderer.render HEAD hook: performs the queued size flip before the frame renders. */
    public static void onRenderHead(Minecraft mc) {
        if (!pending) {
            return;
        }
        pending = false;
        if (mc == null || mc.player == null || mc.level == null || capturing) {
            return;
        }
        try {
            beginCapture(mc);
        } catch (Throwable t) {
            Hyperion.LOGGER.warn("Hi-res screenshot setup failed; restoring sizes", t);
            restore(mc);
            capturing = false;
            notify(mc, "High-res screenshot failed (see log)");
        }
    }

    /** GameRenderer.render RETURN hook: grabs the hires frame, then restores the sizes. */
    public static void onRenderReturn(Minecraft mc) {
        if (!capturing || mc == null) {
            return;
        }
        boolean saved = false;
        String fileName = null;
        try {
            File dir = new File(mc.gameDirectory, "screenshots");
            dir.mkdirs();
            File file = new File(dir, "hires_" + STAMP.format(LocalDateTime.now()) + ".png");
            Screenshot.grab(file, mc.getMainRenderTarget(), component -> {
            });
            saved = file.isFile();
            fileName = file.getName();
        } catch (Throwable t) {
            Hyperion.LOGGER.warn("Hi-res screenshot capture failed", t);
        } finally {
            restore(mc);
            capturing = false;
        }
        if (saved) {
            notify(mc, "Saved high-res screenshot: " + fileName);
            Hyperion.LOGGER.info("Saved high-res screenshot: {}", fileName);
        } else {
            notify(mc, "High-res screenshot failed (see log)");
        }
    }

    private static void beginCapture(Minecraft mc) {
        Window window = mc.getWindow();
        int width = window.getWidth();
        int height = window.getHeight();
        if (width <= 0 || height <= 0
                || width * SCALE_FACTOR > MAX_FRAMEBUFFER_DIMENSION
                || height * SCALE_FACTOR > MAX_FRAMEBUFFER_DIMENSION) {
            throw new IllegalStateException("unsupported window size " + width + "x" + height);
        }

        SAVED_FIELDS.clear();
        if (!setWidthFieldVerified(window, width)) {
            throw new IllegalStateException("framebuffer width field not found/writable");
        }
        if (!setHeightFieldVerified(window, height)) {
            throw new IllegalStateException("framebuffer height field not found/writable");
        }
        if (!setGuiScaleDoubled(window)) {
            throw new IllegalStateException("gui scale field not found/writable");
        }

        mc.resizeDisplay();
        displayResized = true;
        if (mc.getMainRenderTarget().width != width * SCALE_FACTOR
                || mc.getMainRenderTarget().height != height * SCALE_FACTOR) {
            throw new IllegalStateException("main render target did not resize to hires size");
        }
        capturing = true;
        // The capture frame (render + PNG grab) must not pollute frame-time averages.
        DrsController.resetTiming();
        InfoOverlay.resetSampler();
    }

    private static void restore(Minecraft mc) {
        try {
            if (captureWindow != null) {
                for (int i = SAVED_FIELDS.size() - 1; i >= 0; i--) {
                    SavedField saved = SAVED_FIELDS.get(i);
                    try {
                        saved.field().set(captureWindow, saved.value());
                    } catch (Throwable ignored) {
                        // Best effort per field; the resizeDisplay below re-syncs the target.
                    }
                }
            }
        } finally {
            SAVED_FIELDS.clear();
            captureWindow = null;
        }
        if (displayResized && mc != null) {
            try {
                mc.resizeDisplay();
            } catch (Throwable t) {
                Hyperion.LOGGER.warn("Hi-res screenshot size restore failed", t);
            }
        }
        displayResized = false;
        DrsController.resetTiming();
        InfoOverlay.resetSampler();
    }

    private static Object windowOf(SavedField saved) {
        return saved.field().getDeclaringClass() == Window.class
                ? CURRENT_WINDOW : null;
    }

    // The window instance whose fields were saved; set during beginCapture. Rendering is
    // single-threaded, so a plain static holder is safe here.
    private static Window CURRENT_WINDOW;

    private static boolean setWidthFieldVerified(Window window, int originalWidth) {
        CURRENT_WINDOW = window;
        for (String name : new String[]{"framebufferWidth", "width"}) {
            Field field = findField(name);
            if (field == null || !trySetNumeric(field, window, originalWidth * SCALE_FACTOR)) {
                continue;
            }
            if (window.getWidth() == originalWidth * SCALE_FACTOR) {
                return true;
            }
            restoreField(field, window, originalWidth);
        }
        return false;
    }

    private static boolean setHeightFieldVerified(Window window, int originalHeight) {
        CURRENT_WINDOW = window;
        for (String name : new String[]{"framebufferHeight", "height"}) {
            Field field = findField(name);
            if (field == null || !trySetNumeric(field, window, originalHeight * SCALE_FACTOR)) {
                continue;
            }
            if (window.getHeight() == originalHeight * SCALE_FACTOR) {
                return true;
            }
            restoreField(field, window, originalHeight);
        }
        return false;
    }

    private static boolean setGuiScaleDoubled(Window window) {
        for (String name : new String[]{"guiScale", "scaleFactor"}) {
            Field field = findField(name);
            if (field == null) {
                continue;
            }
            try {
                field.setAccessible(true);
                Object current = field.get(window);
                if (!(current instanceof Number number)) {
                    continue;
                }
                SAVED_FIELDS.add(new SavedField(field, current));
                if (field.getType() == double.class || field.getType() == Double.class) {
                    field.setDouble(window, number.doubleValue() * SCALE_FACTOR);
                } else if (field.getType() == int.class || field.getType() == Integer.class) {
                    field.setInt(window, number.intValue() * SCALE_FACTOR);
                } else {
                    SAVED_FIELDS.remove(SAVED_FIELDS.size() - 1);
                    continue;
                }
                return true;
            } catch (Throwable ignored) {
                // Try the next candidate name.
            }
        }
        return false;
    }

    /** Sets a numeric field and records its original value for {@link #restore}. */
    private static boolean trySetNumeric(Field field, Window window, double newValue) {
        try {
            field.setAccessible(true);
            Object current = field.get(window);
            if (!(current instanceof Number)) {
                return false;
            }
            SAVED_FIELDS.add(new SavedField(field, current));
            if (field.getType() == double.class || field.getType() == Double.class) {
                field.setDouble(window, newValue);
            } else if (field.getType() == int.class || field.getType() == Integer.class) {
                field.setInt(window, (int) newValue);
            } else if (field.getType() == long.class || field.getType() == Long.class) {
                field.setLong(window, (long) newValue);
            } else {
                SAVED_FIELDS.remove(SAVED_FIELDS.size() - 1);
                return false;
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void restoreField(Field field, Window window, int originalValue) {
        // Drop the just-saved entry for this field and put the original value back.
        for (int i = SAVED_FIELDS.size() - 1; i >= 0; i--) {
            if (SAVED_FIELDS.get(i).field() == field) {
                try {
                    field.set(window, SAVED_FIELDS.remove(i).value());
                } catch (Throwable ignored) {
                }
                return;
            }
        }
        try {
            field.setInt(window, originalValue);
        } catch (Throwable ignored) {
        }
    }

    private static Field findField(String name) {
        Class<?> type = Window.class;
        while (type != null) {
            try {
                return type.getDeclaredField(name);
            } catch (NoSuchFieldException e) {
                type = type.getSuperclass();
            }
        }
        return null;
    }

    private static void notify(Minecraft mc, String message) {
        try {
            if (mc != null && mc.player != null) {
                mc.player.displayClientMessage(Component.literal(message), false);
            }
        } catch (Throwable ignored) {
            // Chat feedback is best-effort; the outcome is always in the log.
        }
    }
}
