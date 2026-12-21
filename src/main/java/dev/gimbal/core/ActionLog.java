package dev.gimbal.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Schreibt mit, was der Nutzer tut, damit sich Fehler nachvollziehen lassen: eine Zeile je Schritt in
 * {@code logs/actions.log}. Bleibt auf dem Rechner. Hierher gehoeren nie Getipptes, Dateiinhalte oder Befehlszeilen
 * aus dem Terminal, darin koennen Passwoerter stehen. Von jedem Thread aus aufrufbar, wartet nie auf die Platte.
 */
public final class ActionLog {
    private static final Logger LOG = Logger.getLogger(ActionLog.class.getName());
    /** So viele Schritte bleiben im Speicher, etwa fuer den Haenger-Waechter. */
    static final int KEEP = 50;
    private static final long MAX_BYTES = 1_000_000;
    private static final int MAX_LINE = 300;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** Anmeldedaten in einer Adresse, etwa https://name:token@server. */
    private static final Pattern CREDENTIALS = Pattern.compile("://[^/@\\s]+@");

    private final Path file;
    private final BooleanSupplier enabled;
    private final long maxBytes;
    private final Deque<String> recent = new ArrayDeque<>();
    private final ExecutorService writer = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("gimbal-action-log").factory());

    /** @param enabled wird bei jedem Schritt gefragt; aus = nichts merken und nichts schreiben */
    public ActionLog(Path folder, BooleanSupplier enabled) {
        this(folder, enabled, MAX_BYTES);
    }

    ActionLog(Path folder, BooleanSupplier enabled, long maxBytes) {
        this.file = folder.resolve("actions.log");
        this.enabled = enabled;
        this.maxBytes = maxBytes;
    }

    public Path file() {
        return file;
    }

    /** @param step was geschah und wo, etwa "opened file C:\demo\App.java" */
    public void log(String step) {
        if (!enabled.getAsBoolean()) return;
        String line = LocalDateTime.now().format(TIME) + "  " + clean(step);
        synchronized (recent) {
            recent.addLast(line);
            if (recent.size() > KEEP) recent.removeFirst();
            // Im selben Block, damit die Datei dieselbe Reihenfolge hat
            if (!writer.isShutdown()) writer.execute(() -> write(line));
        }
    }

    /** Die letzten Schritte, der neueste zuletzt. */
    public List<String> recent() {
        synchronized (recent) {
            return List.copyOf(recent);
        }
    }

    /** Wartet kurz, bis alles in der Datei steht. Nicht auf dem JavaFX-Thread aufrufen. */
    public void flush() {
        try {
            writer.submit(() -> { }).get(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException | java.util.concurrent.RejectedExecutionException e) {
            LOG.log(Level.FINE, "Bedienprotokoll noch nicht geschrieben", e);
        }
    }

    /** Beim Beenden: schreibt den Rest und nimmt nichts mehr an. */
    public void close() {
        synchronized (recent) {
            writer.shutdown();
        }
        try {
            if (!writer.awaitTermination(2, TimeUnit.SECONDS)) LOG.warning("Bedienprotokoll nicht ganz geschrieben");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    static String clean(String step) {
        String line = CREDENTIALS.matcher(step).replaceAll("://***@").replaceAll("\\s*\\R\\s*", " ").strip();
        return line.length() <= MAX_LINE ? line : line.substring(0, MAX_LINE - 1) + "…";
    }

    private void write(String line) {
        try {
            Files.createDirectories(file.getParent());
            if (Files.exists(file) && Files.size(file) >= maxBytes) {
                Files.move(file, file.resolveSibling("actions-old.log"), StandardCopyOption.REPLACE_EXISTING);
            }
            Files.writeString(file, line + System.lineSeparator(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Bedienschritt nicht geschrieben", e);
        }
    }
}
