package dev.gimbal.files;

import com.fasterxml.jackson.core.type.TypeReference;
import dev.gimbal.core.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Merkt sich besuchte Ordner oder Dateien und sortiert nach Haeufigkeit und Aktualitaet, aehnlich wie zoxide. */
public final class PathHistory {
    private static final Logger LOG = Logger.getLogger(PathHistory.class.getName());
    private static final int MAX_ENTRIES = 400;

    public static final class Visit {
        public int count;
        public long lastVisit;
    }

    /** Kein synchronized: Gelesen wird auch auf virtuellen Threads. */
    private final ReentrantLock lock = new ReentrantLock();
    private final Path file;
    private final Predicate<Path> valid;
    private final Map<String, Visit> visits = new LinkedHashMap<>();

    public PathHistory(Path file, Predicate<Path> valid) {
        this.valid = valid;
        this.file = file;
        if (Files.exists(file)) {
            try {
                Map<String, Visit> saved = Json.MAPPER.readValue(file.toFile(), new TypeReference<Map<String, Visit>>() {});
                if (saved != null) saved.forEach((path, visit) -> {
                    if (visit != null && isPath(path)) visits.put(path, visit);
                });
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Verlauf nicht lesbar", e);
            }
        }
    }

    private static boolean isPath(String s) {
        try {
            Path.of(s);
            return true;
        } catch (InvalidPathException e) {
            return false;
        }
    }

    public void visit(Path dir) {
        lock.lock();
        try {
            Visit v = visits.computeIfAbsent(dir.toString(), k -> new Visit());
            v.count++;
            v.lastVisit = System.currentTimeMillis();
            if (visits.size() > MAX_ENTRIES) {
                long now = System.currentTimeMillis();
                visits.entrySet().stream()
                        .min(Comparator.comparingDouble(e -> rank(e.getValue(), now)))
                        .map(Map.Entry::getKey)
                        .ifPresent(visits::remove);
            }
        } finally {
            lock.unlock();
        }
    }

    public void save() {
        lock.lock();
        try {
            try {
                Json.write(file, visits);
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Verlauf nicht gespeichert", e);
            }
        } finally {
            lock.unlock();
        }
    }

    /** Beste zuerst; nicht mehr vorhandene fallen raus. */
    public List<Path> ranked(int limit) {
        long now = System.currentTimeMillis();
        return sorted(limit, Comparator.comparingDouble(v -> rank(v, now)));
    }

    /** Neueste zuerst. */
    public List<Path> latest(int limit) {
        return sorted(limit, Comparator.comparingLong(v -> v.lastVisit));
    }

    /** Letzter Besuch in diesem Ordner oder darunter, in Millisekunden; 0 = nie. */
    public long lastVisit(Path dir) {
        lock.lock();
        try {
            return visits.entrySet().stream().filter(e -> Path.of(e.getKey()).startsWith(dir))
                    .mapToLong(e -> e.getValue().lastVisit).max().orElse(0);
        } finally {
            lock.unlock();
        }
    }

    private List<Path> sorted(int limit, Comparator<Visit> order) {
        Map<String, Visit> copy;
        lock.lock();
        try {
            copy = new LinkedHashMap<>(visits);
        } finally {
            lock.unlock();
        }
        return copy.entrySet().stream()
                .sorted(Map.Entry.comparingByValue(order.reversed()))
                .map(e -> Path.of(e.getKey()))
                .filter(valid)
                .limit(limit)
                .toList();
    }

    static double rank(Visit v, long now) {
        double hours = (now - v.lastVisit) / 3_600_000.0;
        double weight = hours < 1 ? 4 : hours < 24 ? 2 : hours < 24 * 7 ? 0.5 : 0.25;
        return v.count * weight;
    }
}
