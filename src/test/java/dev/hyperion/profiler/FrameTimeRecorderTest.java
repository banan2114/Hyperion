package dev.hyperion.profiler;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrameTimeRecorderTest {
    @Test
    void recordsWarmupAndMeasuredFramesButStatisticsUseMeasuredOnly() {
        FrameTimeRecorder recorder = new FrameTimeRecorder();
        recorder.start(true, 2, 3);
        recorder.onFrameEnd(0, true, true); // clock only
        for (int i = 1; i <= 5; i++) {
            recorder.onFrameEnd(i * 10_000_000L, true, true);
        }

        assertTrue(recorder.isComplete());
        assertTrue(recorder.isValid());
        assertEquals(2, recorder.warmupSampleCount());
        assertEquals(3, recorder.measuredSampleCount());
        assertEquals(5, recorder.samples().size());
        assertEquals(FrameTimeRecorder.Phase.WARMUP, recorder.samples().get(0).phase());
        assertEquals(FrameTimeRecorder.Phase.MEASURED, recorder.samples().get(2).phase());
        assertEquals(100.0, recorder.statistics().averageFps(), 0.0001);
        assertEquals(10.0, recorder.statistics().averageFrameMs(), 0.0001);
    }

    @Test
    void rejectsRequestedAndActualStateMismatch() {
        FrameTimeRecorder recorder = new FrameTimeRecorder();
        recorder.start(true, 2, 3);
        recorder.onFrameEnd(0, false, false);

        assertFalse(recorder.isValid());
        assertFalse(recorder.isComplete());
        assertTrue(recorder.invalidReason().contains("requested=true"));
        assertEquals(0, recorder.measuredSampleCount());
    }

    @Test
    void rejectsRendererPresenceMismatch() {
        FrameTimeRecorder recorder = new FrameTimeRecorder();
        recorder.start(false, 0, 1);
        recorder.onFrameEnd(0, false, true);

        assertFalse(recorder.isValid());
        assertTrue(recorder.invalidReason().contains("rendererPresent=true"));
    }

    @Test
    void resetClockDoesNotCreateAFrameSample() {
        FrameTimeRecorder recorder = new FrameTimeRecorder();
        recorder.start(false, 0, 1);
        recorder.onFrameEnd(0, false, false);
        recorder.resetClock();
        recorder.onFrameEnd(10_000_000L, false, false); // new clock only
        recorder.onFrameEnd(20_000_000L, false, false);

        assertEquals(1, recorder.samples().size());
        assertEquals(10_000_000L, recorder.samples().get(0).durationNanos());
        assertTrue(recorder.isValid());
    }

    @Test
    void rejectsNonPositiveFrameCounts() {
        FrameTimeRecorder recorder = new FrameTimeRecorder();
        assertThrows(IllegalArgumentException.class, () -> recorder.start(true, -1, 1));
        assertThrows(IllegalArgumentException.class, () -> recorder.start(true, 0, 0));
    }
}
