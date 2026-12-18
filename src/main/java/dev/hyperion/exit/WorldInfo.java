package dev.hyperion.exit;

/**
 * Информация о мире, который сохраняется в фоне (порт FastQuit).
 */
public class WorldInfo {

    /**
     * Мир был удалён, пока сохранялся — отменяем сохранение.
     */
    public boolean deleted = false;

    private final long startedSaving = System.currentTimeMillis();

    /**
     * @return время, прошедшее с начала сохранения (например "12s" или "1min 5s")
     */
    public String getTimeSaving() {
        long sec = Math.round((System.currentTimeMillis() - startedSaving) / 1000.0);
        return sec < 60 ? (sec + "s") : (sec / 60 + "min " + sec % 60 + "s");
    }
}
