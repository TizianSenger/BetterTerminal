package dev.gimbal;

import javafx.application.Platform;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** JavaFX in Tests: Toolkit starten, Arbeit auf dem richtigen Thread, auf Ergebnisse warten. */
public final class Fx {
    private static boolean started;

    private Fx() {}

    public static synchronized void start() {
        if (started) return;
        started = true;
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    public static <T> T get(Callable<T> work) throws Exception {
        start();
        CompletableFuture<T> f = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                f.complete(work.call());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        return f.get(30, TimeUnit.SECONDS);
    }

    public interface Work {
        void run() throws Exception;
    }

    public static void run(Work work) throws Exception {
        get(() -> {
            work.run();
            return null;
        });
    }

    /** Wartet, bis die Bedingung gilt. Sie wird auf dem JavaFX-Thread geprueft. */
    public static void await(String what, double seconds, BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + (long) (seconds * 1e9);
        while (!get(condition::getAsBoolean)) {
            assertTrue(System.nanoTime() < end, "Zeitüberschreitung: " + what);
            Thread.sleep(50);
        }
    }
}
