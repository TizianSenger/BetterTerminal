package dev.gimbal.lsp;

import dev.gimbal.core.Texts;
import com.sun.nio.file.ExtendedWatchEventModifier;
import org.eclipse.lsp4j.FileChangeType;

import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Meldet Aenderungen, die am Editor vorbei passieren, z. B. durch {@code git pull} im Terminal.
 * Nutzt die Ueberwachung ganzer Ordnerbaeume, die es nur unter Windows gibt.
 */
final class ProjectWatcher {
    private static final Logger LOG = Logger.getLogger(ProjectWatcher.class.getName());
    private static final Set<String> IGNORED = Set.of(".git", "target", "build", "bin", "out", "node_modules", ".gradle", ".idea");
    private static final int QUIET_MS = 400;
    /** Spaetestens dann melden, auch wenn ein Programm staendig Dateien schreibt. */
    private static final long LONGEST_MS = 3000;

    private final WatchService service;

    private ProjectWatcher(WatchService service) {
        this.service = service;
    }

    /** Null, wenn das System das nicht kann. */
    @SuppressWarnings("PMD.CloseResource") // gehoert danach dem Waechter, stop() schliesst ihn
    static ProjectWatcher start(Path root, Consumer<Map<Path, FileChangeType>> onChange) {
        WatchService service = null;
        try {
            service = root.getFileSystem().newWatchService();
            root.register(service, new WatchEvent.Kind<?>[]{StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_MODIFY, StandardWatchEventKinds.ENTRY_DELETE}, ExtendedWatchEventModifier.FILE_TREE);
            ProjectWatcher w = new ProjectWatcher(service);
            Thread.ofPlatform().daemon().name("gimbal-watch").start(() -> w.loop(root, onChange));
            return w;
        } catch (IOException | UnsupportedOperationException e) {
            close(service);
            LOG.log(Level.FINE, "Keine Dateiueberwachung fuer " + root, e);
            return null;
        }
    }

    /** Sammelt, bis kurz Ruhe ist: Ein Branch-Wechsel aendert oft hunderte Dateien auf einmal. */
    private void loop(Path root, Consumer<Map<Path, FileChangeType>> onChange) {
        Map<Path, FileChangeType> pending = new LinkedHashMap<>();
        long since = 0;
        try {
            while (true) {
                WatchKey key = pending.isEmpty() ? service.take() : service.poll(QUIET_MS, TimeUnit.MILLISECONDS);
                if (key == null || !pending.isEmpty() && System.nanoTime() - since > LONGEST_MS * 1_000_000) {
                    onChange.accept(new LinkedHashMap<>(pending));
                    pending.clear();
                    if (key == null) continue;
                }
                if (pending.isEmpty()) since = System.nanoTime();
                for (WatchEvent<?> e : key.pollEvents()) {
                    if (!(e.context() instanceof Path relative) || !relevant(relative)) continue;
                    pending.put(root.resolve(relative), e.kind() == StandardWatchEventKinds.ENTRY_CREATE ? FileChangeType.Created
                            : e.kind() == StandardWatchEventKinds.ENTRY_DELETE ? FileChangeType.Deleted : FileChangeType.Changed);
                }
                if (!key.reset()) return; // Ordner geloescht
            }
        } catch (InterruptedException | ClosedWatchServiceException e) {
            Thread.currentThread().interrupt();
        }
    }

    static boolean relevant(Path relative) {
        for (Path part : relative) if (IGNORED.contains(part.toString())) return false;
        return Texts.name(relative).indexOf('.') > 0;
    }

    void stop() {
        close(service);
    }

    private static void close(WatchService service) {
        if (service == null) return;
        try {
            service.close();
        } catch (IOException ignored) {
            // beim Beenden egal
        }
    }
}
