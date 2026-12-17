package dev.gimbal.editor;

import dev.gimbal.core.Json;
import dev.gimbal.ui.FileTab;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Ungespeicherter Text, damit er einen Absturz uebersteht. Je Datei liegt hoechstens ein Entwurf im Profil; nach dem
 * Speichern oder Verwerfen ist er weg. Geschrieben wird nacheinander, sonst koennte ein alter Stand den neuen ueberholen.
 */
public final class Drafts {
    private static final Logger LOG = Logger.getLogger(Drafts.class.getName());
    /** Groessere Texte bei jeder Tipppause zu schreiben, waere zu viel. */
    static final int MAX_CHARS = 5_000_000;

    /** @param modified Stand der Datei, auf dem der Text beruht; leer = es gab sie noch nicht */
    record Draft(String path, String modified, String text) {
        FileTime base() {
            try {
                return modified == null || modified.isEmpty() ? null : FileTime.from(Instant.parse(modified));
            } catch (DateTimeException e) {
                return null;
            }
        }
    }

    private final Path folder;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("drafts").factory());

    public Drafts(Path folder) {
        this.folder = folder;
    }

    private Path fileOf(Path file) {
        return folder.resolve(UUID.nameUUIDFromBytes(FileTab.keyOf(file).getBytes(StandardCharsets.UTF_8)) + ".json");
    }

    void keep(Path file, String text, FileTime base) {
        later(() -> Json.write(fileOf(file), new Draft(file.toString(), base == null ? "" : base.toInstant().toString(), text)));
    }

    void forget(Path file) {
        later(() -> Files.deleteIfExists(fileOf(file)));
    }

    /** Was im Hintergrund fehlschlagen darf. */
    @FunctionalInterface
    private interface Step {
        void run() throws IOException;
    }

    private void later(Step step) {
        if (worker.isShutdown()) return;
        worker.execute(() -> {
            try {
                step.run();
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Entwurf nicht gesichert", e);
            }
        });
    }

    /** Blockiert, bis alles bisher Gemeldete geschrieben ist; nicht auf dem JavaFX-Thread. */
    Optional<Draft> find(Path file) throws InterruptedException {
        try {
            return worker.submit(() -> read(fileOf(file))).get();
        } catch (ExecutionException e) {
            return Optional.empty();
        }
    }

    private static Optional<Draft> read(Path stored) {
        if (!Files.isRegularFile(stored)) return Optional.empty();
        try {
            Draft d = Json.MAPPER.readValue(stored.toFile(), Draft.class);
            return Optional.ofNullable(d).filter(x -> x.path != null && x.text != null);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Entwurf nicht lesbar: " + stored, e);
            return Optional.empty();
        }
    }

    /** Dateien mit ungespeichertem Text vom letzten Mal. */
    public List<Path> files() {
        List<Path> files = new ArrayList<>();
        if (!Files.isDirectory(folder)) return files;
        try (Stream<Path> stored = Files.list(folder)) {
            for (Path p : stored.filter(f -> f.toString().endsWith(".json")).sorted().toList()) {
                read(p).ifPresent(d -> {
                    try {
                        files.add(Path.of(d.path));
                    } catch (InvalidPathException e) {
                        LOG.log(Level.WARNING, "Entwurf mit ungueltigem Pfad: " + p, e);
                    }
                });
            }
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Entwuerfe nicht lesbar", e);
        }
        return files;
    }

    /** Wartet beim Beenden kurz, damit Verworfenes nicht beim naechsten Start wiederkommt. */
    public void close() {
        worker.shutdown();
        try {
            if (!worker.awaitTermination(2, TimeUnit.SECONDS)) LOG.warning("Entwuerfe nicht fertig geschrieben");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
