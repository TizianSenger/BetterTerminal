package dev.gimbal.debug;

import com.fasterxml.jackson.core.type.TypeReference;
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
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Haltepunkte aller Dateien, auch ueber einen Neustart hinweg. Zeilen ab 1. Nur auf dem JavaFX-Thread benutzen. */
public final class Breakpoints {
    private static final Logger LOG = Logger.getLogger(Breakpoints.class.getName());
    private static final Pattern PACKAGE = Pattern.compile("(?m)^\\s*package\\s+([\\p{L}\\p{N}_$.]+)\\s*;");

    private final Path store;
    private final Map<Path, TreeSet<Integer>> lines = new LinkedHashMap<>();
    private final List<Runnable> listeners = new ArrayList<>();
    private final AtomicLong version = new AtomicLong();
    private final ReentrantLock writing = new ReentrantLock();

    public Breakpoints(Path store) {
        this.store = store;
        if (!Files.isRegularFile(store)) return;
        try {
            Map<String, List<Integer>> saved = Json.MAPPER.readValue(store.toFile(), new TypeReference<>() { });
            if (saved == null) return; // die Datei enthaelt nur "null"
            saved.forEach((file, list) -> {
                if (list != null) lines.put(Path.of(file), new TreeSet<>(list.stream().filter(n -> n != null && n > 0).toList()));
            });
        } catch (IOException | InvalidPathException e) {
            LOG.log(Level.WARNING, "Haltepunkte nicht lesbar", e);
        }
    }

    public Set<Integer> of(Path file) {
        return lines.containsKey(file) ? Set.copyOf(lines.get(file)) : Set.of();
    }

    public boolean has(Path file, int line) {
        return lines.containsKey(file) && lines.get(file).contains(line);
    }

    public void toggle(Path file, int line) {
        TreeSet<Integer> own = lines.computeIfAbsent(file, f -> new TreeSet<>());
        if (!own.remove(line)) own.add(line);
        if (own.isEmpty()) lines.remove(file);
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
        TreeSet<Integer> own = lines.get(file);
        if (own == null || removed == inserted && removed == 0) return;
        TreeSet<Integer> moved = new TreeSet<>();
        for (int n : own) {
            if (n < line || n == line && !(atStart && removed == 0)) moved.add(n);
            else if (n <= line + removed && removed > 0) moved.add(line);
            else moved.add(n - removed + inserted);
        }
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
        Map<String, List<Integer>> now = new LinkedHashMap<>();
        lines.forEach((f, l) -> now.put(f.toString(), List.copyOf(l)));
        long mine = version.incrementAndGet();
        Async.run(() -> save(now, mine));
        List.copyOf(listeners).forEach(Runnable::run);
    }

    /** Zwei schnelle Klicks duerfen sich nicht ueberholen: Geschrieben wird nur der neueste Stand. */
    private void save(Map<String, List<Integer>> now, long mine) {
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
    Map<Path, Set<Integer>> snapshot() {
        Map<Path, Set<Integer>> copy = new LinkedHashMap<>();
        lines.forEach((file, l) -> copy.put(file, Set.copyOf(l)));
        return copy;
    }

    /** In der Form, die das laufende Programm kennt. Liest die Pakete aus den Dateien. */
    static List<DebugSession.Lines> forSession(Map<Path, Set<Integer>> snapshot) {
        List<DebugSession.Lines> all = new ArrayList<>();
        snapshot.forEach((file, l) -> {
            if (file.toString().endsWith(".java")) all.add(new DebugSession.Lines(sourceOf(file), l));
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
