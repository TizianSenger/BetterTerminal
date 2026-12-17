package dev.gimbal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SingleInstanceTest {
    @TempDir
    Path dir;

    @Test
    void secondStartShowsTheFirstWindow() throws Exception {
        SingleInstance first = SingleInstance.claim(dir, Duration.ofSeconds(1)).orElseThrow();
        AtomicInteger shown = new AtomicInteger();
        first.ready(done -> {
            shown.incrementAndGet();
            done.run();
        });
        assertTrue(SingleInstance.claim(dir, Duration.ofSeconds(5)).isEmpty());
        assertTrue(SingleInstance.claim(dir, Duration.ofSeconds(5)).isEmpty());
        assertEquals(2, shown.get());
        first.release();
        SingleInstance next = SingleInstance.claim(dir, Duration.ofSeconds(1)).orElseThrow();
        next.release();
    }

    @Test
    void startsAnywayWhenTheFirstOneHangs() throws Exception {
        SingleInstance hanging = SingleInstance.claim(dir, Duration.ofSeconds(1)).orElseThrow();
        SingleInstance second = SingleInstance.claim(dir, Duration.ofMillis(700)).orElseThrow();
        second.release();
        hanging.release();
    }

    @Test
    void waitsForOneThatIsJustClosing() throws Exception {
        SingleInstance closing = SingleInstance.claim(dir, Duration.ofSeconds(1)).orElseThrow();
        closing.stopListening();
        Thread.ofVirtual().start(() -> {
            try {
                Thread.sleep(600);
            } catch (InterruptedException e) {
                return;
            }
            closing.release();
        });
        long start = System.nanoTime();
        SingleInstance next = SingleInstance.claim(dir, Duration.ofSeconds(8)).orElseThrow();
        long millis = (System.nanoTime() - start) / 1_000_000;
        assertTrue(millis >= 400 && millis < 6000, "gewartet: " + millis);
        next.release();
    }
}
