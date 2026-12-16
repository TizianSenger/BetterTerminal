package dev.gimbal.core;

import javafx.application.Platform;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Hintergrundarbeit auf virtuellen Threads, Ergebnis zurueck auf dem JavaFX-Thread. */
public final class Async {
    private static final Logger LOG = Logger.getLogger(Async.class.getName());
    private static final ExecutorService POOL = Executors.newVirtualThreadPerTaskExecutor();

    private Async() {}

    public static <T> void run(Callable<T> work, Consumer<T> onSuccess, Consumer<Throwable> onError) {
        POOL.execute(() -> {
            T result;
            try {
                result = work.call();
            } catch (Throwable t) {
                Platform.runLater(() -> onError.accept(t));
                return;
            }
            Platform.runLater(() -> onSuccess.accept(result));
        });
    }

    public static <T> void run(Callable<T> work, Consumer<T> onSuccess) {
        run(work, onSuccess, t -> LOG.log(Level.WARNING, "Hintergrundaufgabe fehlgeschlagen", t));
    }

    public static void run(Runnable work) {
        POOL.execute(() -> {
            try {
                work.run();
            } catch (Throwable t) {
                LOG.log(Level.WARNING, "Hintergrundaufgabe fehlgeschlagen", t);
            }
        });
    }
}
