package dev.gimbal.companion;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class SystemSenseTest {
    private final SystemSense.MusicDetector ears = new SystemSense.MusicDetector();

    private boolean play(double level, double seconds) {
        boolean on = false;
        for (double t = 0; t < seconds; t += 0.25) on = ears.add(level, 0.25);
        return on;
    }

    @Test
    void ignoresBeepsAndBridgesPauses() {
        assertFalse(play(0.4, 1), "ein Hinweiston ist keine Musik");
        assertFalse(play(0, 3));
        assertFalse(play(0.4, 1), "auch der zweite nicht");
        play(0, 2);
        assertTrue(play(0.2, 4));
        assertTrue(play(0, 4), "Pause zwischen zwei Liedern");
        assertTrue(play(0.2, 1));
        assertFalse(play(0, 7), "Musik aus");
    }

    @Test
    void readsTheRealSystemWithoutCrashing() throws Exception {
        CountDownLatch failed = new CountDownLatch(1);
        Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> failed.countDown());
        SystemSense sense = new SystemSense(s -> { });
        assertFalse(failed.await(1500, TimeUnit.MILLISECONDS));
        sense.stop();
        Thread.setDefaultUncaughtExceptionHandler(old);
    }
}
