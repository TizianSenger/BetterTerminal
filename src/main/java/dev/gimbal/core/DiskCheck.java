package dev.gimbal.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Fragt die Platte, ob es eine Datei oder einen Ordner gibt, aber nicht auf dem JavaFX-Thread: Ein weggefallenes
 * Netzlaufwerk antwortet unter Windows erst nach vielen Sekunden, so lange stuende sonst das ganze Fenster.
 */
public final class DiskCheck {
    public enum Kind { FILE, DIRECTORY, MISSING }

    /** So lange darf eine Antwort dauern, bevor sie im Hintergrund weiterlaeuft. Eine lokale Platte ist viel schneller. */
    public static final long WAIT_MS = 300;
    private static final ExecutorService POOL = Executors.newVirtualThreadPerTaskExecutor();

    private DiskCheck() {}

    public static Kind kind(Path p) {
        try {
            if (Files.isRegularFile(p)) return Kind.FILE;
            if (Files.isDirectory(p)) return Kind.DIRECTORY;
        } catch (RuntimeException e) {
            // z. B. ein Pfad, den das Dateisystem nicht versteht
        }
        return Kind.MISSING;
    }

    /** Fragt im Hintergrund; die Antwort kommt, wann die Platte will. */
    public static CompletableFuture<Kind> ask(Path p) {
        return CompletableFuture.supplyAsync(() -> kind(p), POOL);
    }

    /** Die Antwort, wenn sie innerhalb von {@link #WAIT_MS} da ist; sonst null, und die Frage laeuft weiter. */
    public static Kind quick(CompletableFuture<Kind> asked, long waitMillis) {
        try {
            return asked.get(waitMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException e) {
            return Kind.MISSING;
        }
    }

    /** Fuer Meldungen: das Laufwerk oder die Freigabe, etwa "\\\\server\\share\\" oder "D:\\". */
    public static String drive(Path p) {
        Path root = p.toAbsolutePath().getRoot();
        return root == null ? p.toString() : root.toString();
    }
}
