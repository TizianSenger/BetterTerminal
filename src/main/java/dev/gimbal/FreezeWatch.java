package dev.gimbal;

import javafx.application.Platform;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Bemerkt, wenn das Fenster haengt ("antwortet nicht"), und schreibt dann auf, woran: alle Threads mit ihren
 * Aufrufen, vorneweg der JavaFX-Thread. Ein haengendes Fenster hinterlaesst sonst keine Spur, denn wer haengt, kann
 * nichts mehr melden. Laeuft auf einem eigenen Thread und kostet fast nichts.
 */
final class FreezeWatch {
    private static final Logger LOG = Logger.getLogger(FreezeWatch.class.getName());
    /** Ab so langer Pause gilt das Fenster als eingefroren. */
    static final long FREEZE_MS = 5_000;
    private static final long TICK_MS = 1_000;
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

    private final Path logs;
    private final Consumer<String> recovered;
    private final Supplier<List<String>> steps;
    private volatile long lastAnswer = System.nanoTime();
    private volatile boolean running = true;
    private Thread thread;

    /**
     * @param steps     die letzten Bedienschritte; sie stehen im Bericht ueber den Threads
     * @param recovered bekommt nach einem Haenger eine kurze Meldung, auf dem JavaFX-Thread
     */
    FreezeWatch(Path logs, Supplier<List<String>> steps, Consumer<String> recovered) {
        this.steps = steps;
        this.logs = logs;
        this.recovered = recovered;
    }

    void start() {
        thread = Thread.ofPlatform().daemon().name("gimbal-freeze-watch").start(this::watch);
    }

    void stop() {
        running = false;
        if (thread != null) thread.interrupt();
    }

    private void watch() {
        boolean frozen = false;
        long frozenSince = 0;
        Path report = null;
        boolean[] asked = {false};
        while (running) {
            if (!asked[0]) {
                asked[0] = true;
                try {
                    Platform.runLater(() -> {
                        lastAnswer = System.nanoTime();
                        asked[0] = false;
                    });
                } catch (IllegalStateException e) {
                    return; // JavaFX ist beendet
                }
            }
            try {
                Thread.sleep(TICK_MS);
            } catch (InterruptedException e) {
                return;
            }
            long silent = (System.nanoTime() - lastAnswer) / 1_000_000;
            if (!frozen && silent >= FREEZE_MS) {
                frozen = true;
                frozenSince = lastAnswer;
                report = write(silent);
            } else if (frozen && silent < FREEZE_MS) {
                frozen = false;
                long seconds = Math.round((lastAnswer - frozenSince) / 1e9);
                String where = report == null ? "" : ", details in " + report;
                LOG.warning("Das Fenster stand " + seconds + " s still" + where);
                String text = "The window was frozen for " + seconds + " s" + where;
                Platform.runLater(() -> recovered.accept(text));
            }
        }
    }

    /** Alle Threads samt Aufrufen in eine eigene Datei, der JavaFX-Thread zuerst. */
    private Path write(long silentMillis) {
        String dump = dump();
        LOG.warning("Das Fenster antwortet seit " + silentMillis / 1000 + " s nicht. JavaFX-Thread:\n" + fxThread(dump));
        try {
            Files.createDirectories(logs);
            Path file = logs.resolve("freeze-" + LocalDateTime.now().format(FILE_TIME) + ".txt");
            Files.writeString(file, "Gimbal: window not responding for " + silentMillis / 1000 + " s\n\n" + lastSteps() + dump, StandardCharsets.UTF_8);
            return file;
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Thread-Auszug nicht geschrieben", e);
            return null;
        }
    }

    /** Was der Nutzer vor dem Haenger getan hat; leer, wenn das Protokoll abgeschaltet ist. */
    private String lastSteps() {
        List<String> last = steps.get();
        return last.isEmpty() ? "" : "Last actions:\n" + String.join("\n", last) + "\n\n";
    }

    static String dump() {
        StringBuilder fx = new StringBuilder();
        StringBuilder rest = new StringBuilder();
        for (ThreadInfo t : ManagementFactory.getThreadMXBean().dumpAllThreads(true, true)) {
            StringBuilder target = t.getThreadName().startsWith("JavaFX Application Thread") ? fx : rest;
            target.append('"').append(t.getThreadName()).append("\" ").append(t.getThreadState());
            if (t.getLockName() != null) target.append(" waiting for ").append(t.getLockName());
            if (t.getLockOwnerName() != null) target.append(" held by \"").append(t.getLockOwnerName()).append('"');
            target.append('\n');
            // ThreadInfo.toString kuerzt auf 8 Aufrufe; hier zaehlt der ganze Weg
            for (StackTraceElement e : t.getStackTrace()) target.append("    at ").append(e).append('\n');
            target.append('\n');
        }
        return fx.append(rest).toString();
    }

    private static String fxThread(String dump) {
        int end = dump.indexOf("\n\n");
        return end < 0 ? dump : dump.substring(0, end);
    }
}
