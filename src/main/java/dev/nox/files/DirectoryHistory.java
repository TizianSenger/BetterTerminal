package dev.nox.files;

import com.fasterxml.jackson.core.type.TypeReference;
import dev.nox.core.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Merkt sich besuchte Ordner und sortiert nach Haeufigkeit und Aktualitaet, aehnlich wie zoxide. */
public final class DirectoryHistory {
    private static final Logger LOG = Logger.getLogger(DirectoryHistory.class.getName());
    private static final int MAX_ENTRIES = 400;

    public static final class Visit {
        public int count;
        public long lastVisit;
    }

    private final Path file;
    private final Map<String, Visit> visits = new LinkedHashMap<>();

    public DirectoryHistory(Path file) {
        this.file = file;
        if (Files.exists(file)) {
            try {
                visits.putAll(Json.MAPPER.readValue(file.toFile(), new TypeReference<Map<String, Visit>>() {}));
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Ordnerverlauf nicht lesbar", e);
            }
        }
    }

    public synchronized void visit(Path dir) {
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
    }

    public synchronized void save() {
        try {
            Json.MAPPER.writeValue(file.toFile(), visits);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Ordnerverlauf nicht gespeichert", e);
        }
    }

    /** Beste Ordner zuerst; nicht mehr vorhandene fallen raus. */
    public List<Path> ranked(int limit) {
        Map<String, Visit> copy;
        synchronized (this) {
            copy = new LinkedHashMap<>(visits);
        }
        long now = System.currentTimeMillis();
        return copy.entrySet().stream()
                .sorted(Comparator.comparingDouble((Map.Entry<String, Visit> e) -> rank(e.getValue(), now)).reversed())
                .map(e -> Path.of(e.getKey()))
                .filter(Files::isDirectory)
                .limit(limit)
                .toList();
    }

    static double rank(Visit v, long now) {
        double hours = (now - v.lastVisit) / 3_600_000.0;
        double weight = hours < 1 ? 4 : hours < 24 ? 2 : hours < 24 * 7 ? 0.5 : 0.25;
        return v.count * weight;
    }
}
