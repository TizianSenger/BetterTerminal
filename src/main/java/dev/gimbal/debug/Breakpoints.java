package dev.gimbal.debug;

import com.fasterxml.jackson.databind.JsonNode;
import dev.gimbal.core.Async;
import dev.gimbal.core.Json;
import dev.gimbal.core.Texts;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Haltepunkte aller Dateien samt ihren Bedingungen, auch ueber einen Neustart hinweg. Zeilen ab 1. Nur auf dem JavaFX-Thread benutzen. */
public final class Breakpoints {
    private static final Logger LOG = Logger.getLogger(Breakpoints.class.getName());
    /** Java mit Semikolon, Kotlin und Groovy ohne. */
    private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+([\\p{L}\\p{N}_$.]+)\\s*(?:;|$)");

    private final Path store;
    /** Zeile und Bedingung; leer = immer anhalten. */
    private final Map<Path, TreeMap<Integer, String>> lines = new LinkedHashMap<>();
    private final List<Runnable> listeners = new ArrayList<>();
    private final AtomicLong version = new AtomicLong();
    private final ReentrantLock writing = new ReentrantLock();

    public Breakpoints(Path store) {
        this.store = store;
        if (!Files.isRegularFile(store)) return;
        try {
            JsonNode saved = Json.MAPPER.readTree(store.toFile());
            for (Map.Entry<String, JsonNode> file : saved.properties()) {
                TreeMap<Integer, String> own = new TreeMap<>();
                // Ohne Bedingung steht nur die Zeile da, wie frueher bei allen
                for (JsonNode n : file.getValue()) {
                    int line = n.isObject() ? n.path("line").asInt() : n.asInt();
                    if (line > 0) own.put(line, n.path("condition").asText(""));
                }
                if (!own.isEmpty()) lines.put(Path.of(file.getKey()), own);
            }
        } catch (IOException | InvalidPathException e) {
            LOG.log(Level.WARNING, "Haltepunkte nicht lesbar", e);
        }
    }

    public Set<Integer> of(Path file) {
        return lines.containsKey(file) ? Set.copyOf(lines.get(file).keySet()) : Set.of();
    }

    public boolean has(Path file, int line) {
        return lines.containsKey(file) && lines.get(file).containsKey(line);
    }

    public void toggle(Path file, int line) {
        TreeMap<Integer, String> own = lines.computeIfAbsent(file, f -> new TreeMap<>());
        if (own.remove(line) == null) own.put(line, "");
        if (own.isEmpty()) lines.remove(file);
        changed();
    }

    /** Leer = haelt immer an. */
    public String condition(Path file, int line) {
        return has(file, line) ? lines.get(file).get(line) : "";
    }

    /** Haelt nur noch an, wenn die Bedingung stimmt; fehlt der Haltepunkt, entsteht er dabei. */
    public void setCondition(Path file, int line, String condition) {
        lines.computeIfAbsent(file, f -> new TreeMap<>()).put(line, condition.strip());
        changed();
    }

    public void clear() {
        lines.clear();
        changed();
    }

    public boolean isEmpty() {
        return lines.isEmpty();
    }

    /**
     * Beim Tippen wandern die Haltepunkte mit.
     *
     * @param line     Zeile der Aenderung, ab 1
     * @param atStart  ob sie ganz am Zeilenanfang liegt; dann rutscht auch diese Zeile selbst
     * @param removed  weggefallene Umbrueche
     * @param inserted neue Umbrueche
     */
    public void edited(Path file, int line, boolean atStart, int removed, int inserted) {
        TreeMap<Integer, String> own = lines.get(file);
        if (own == null || removed == inserted && removed == 0) return;
        TreeMap<Integer, String> moved = new TreeMap<>();
        own.forEach((n, condition) -> {
            if (n < line || n == line && !(atStart && removed == 0)) moved.put(n, condition);
            else if (n <= line + removed && removed > 0) moved.putIfAbsent(line, condition);
            else moved.put(n - removed + inserted, condition);
        });
        if (moved.equals(own)) return;
        lines.put(file, moved);
        changed();
    }

    /** @return zum Abmelden */
    public Runnable onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void changed() {
        Map<String, List<Object>> now = new LinkedHashMap<>();
        lines.forEach((f, l) -> {
            List<Object> all = new ArrayList<>();
            l.forEach((line, condition) -> all.add(condition.isEmpty() ? line : Map.of("line", line, "condition", condition)));
            now.put(f.toString(), all);
        });
        long mine = version.incrementAndGet();
        Async.run(() -> save(now, mine));
        List.copyOf(listeners).forEach(Runnable::run);
    }

    /** Zwei schnelle Klicks duerfen sich nicht ueberholen: Geschrieben wird nur der neueste Stand. */
    private void save(Map<String, List<Object>> now, long mine) {
        writing.lock();
        try {
            if (mine == version.get()) Json.write(store, now);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Haltepunkte nicht gespeichert", e);
        } finally {
            writing.unlock();
        }
    }

    /** Der jetzige Stand, um ihn im Hintergrund mit {@link #forSession} umzurechnen. */
    Map<Path, Map<Integer, String>> snapshot() {
        Map<Path, Map<Integer, String>> copy = new LinkedHashMap<>();
        lines.forEach((file, l) -> copy.put(file, Map.copyOf(l)));
        return copy;
    }

    /** In der Form, die ein Java-Programm kennt. Liest die Pakete aus den Dateien. */
    static List<DebugSession.Lines> forSession(Map<Path, Map<Integer, String>> snapshot) {
        List<DebugSession.Lines> all = new ArrayList<>();
        snapshot.forEach((file, l) -> {
            if (file.toString().endsWith(".java") || JvmLanguages.handles(file)) all.add(new DebugSession.Lines(sourceOf(file), l));
        });
        return all;
    }

    /** "demo/App.java" zu einer Datei im Paket demo. */
    static String sourceOf(Path file) {
        String folder = "";
        try {
            Matcher m = PACKAGE.matcher(Files.readString(file));
            if (m.find()) folder = m.group(1).replace('.', '/') + "/";
        } catch (IOException e) {
            LOG.log(Level.FINE, "Paket unbekannt: " + file, e);
        }
        return folder + Texts.name(file);
    }
}
