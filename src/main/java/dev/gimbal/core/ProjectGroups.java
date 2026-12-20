package dev.gimbal.core;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Die offenen Projektgruppen. Welche offen sind, steht in den Einstellungen, damit sie nach einem Neustart wieder da
 * sind. Die Liste selbst ist von jedem Thread lesbar ({@link #containing}), geaendert wird sie auf dem JavaFX-Thread.
 */
public final class ProjectGroups {
    private static final Logger LOG = Logger.getLogger(ProjectGroups.class.getName());
    /** Fuer {@code Spaces.rootOf}, das auch im Hintergrund laeuft. */
    private static volatile List<ProjectGroup> current = List.of();

    private final SettingsStore settings;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    public ProjectGroups(SettingsStore settings) {
        this.settings = settings;
        List<ProjectGroup> found = new ArrayList<>();
        for (String f : settings.get().files.groups) {
            try {
                found.add(ProjectGroup.load(Path.of(f)));
            } catch (IOException | RuntimeException e) {
                // Datei weg oder kaputt: Die Gruppe faellt weg, die Ordner bleiben normale Projekte
                LOG.log(Level.INFO, "Projektgruppe nicht lesbar: " + f, e);
            }
        }
        current = List.copyOf(found);
    }

    /** Die Gruppe, zu der dieser Ordner gehoert. Liegt er in mehreren, gilt die zuerst geoeffnete. */
    public static Optional<ProjectGroup> containing(Path dir) {
        if (dir == null) return Optional.empty();
        for (ProjectGroup g : current) if (g.contains(dir)) return Optional.of(g);
        return Optional.empty();
    }

    /** Die Gruppe mit dieser Datei, also diesem Space. */
    public static Optional<ProjectGroup> byFile(Path file) {
        if (file == null) return Optional.empty();
        for (ProjectGroup g : current) if (g.file().equals(file)) return Optional.of(g);
        return Optional.empty();
    }

    public List<ProjectGroup> all() {
        return current;
    }

    /** Oeffnet die Gruppe aus dieser Datei; war sie schon offen, wird sie neu gelesen. */
    public ProjectGroup open(Path file) throws IOException {
        ProjectGroup g = ProjectGroup.load(file);
        replace(g);
        return g;
    }

    /** Legt eine neue Gruppe an und oeffnet sie. */
    public ProjectGroup create(String name, Path file, List<Path> folders) throws IOException {
        if (folders.isEmpty()) throw new IOException("A project group needs at least one folder.");
        ProjectGroup g = new ProjectGroup(name, file.toAbsolutePath().normalize(),
                folders.stream().map(f -> f.toAbsolutePath().normalize()).distinct().toList());
        g.save();
        replace(g);
        return g;
    }

    /** Nimmt einen Ordner in die Gruppe auf und schreibt die Datei. */
    public ProjectGroup add(ProjectGroup group, Path folder) throws IOException {
        ProjectGroup g = group.with(folder);
        g.save();
        replace(g);
        return g;
    }

    /** Schliesst die Gruppe; die Datei bleibt, die Ordner sind wieder einzelne Projekte. */
    public void close(ProjectGroup group) {
        List<ProjectGroup> now = new ArrayList<>(current);
        now.removeIf(g -> g.file().equals(group.file()));
        store(now);
    }

    /** Stand der Gruppendateien beim letzten Lesen, um Aenderungen von Hand zu bemerken. */
    private final java.util.Map<Path, FileStamp> stamps = new java.util.concurrent.ConcurrentHashMap<>();
    private boolean checking;

    /**
     * Liest Gruppendateien neu, die sich geaendert haben, etwa nach "Project group: edit file". Die Platte wird im
     * Hintergrund gefragt; auf dem JavaFX-Thread aufrufen.
     */
    public void reloadChanged() {
        if (checking || current.isEmpty()) return;
        checking = true;
        List<ProjectGroup> asked = current;
        Async.run(() -> {
            List<ProjectGroup> changed = new ArrayList<>();
            for (ProjectGroup g : asked) {
                FileStamp known = stamps.get(g.file());
                FileStamp now = java.nio.file.Files.isRegularFile(g.file()) ? FileStamp.of(g.file()) : null;
                if (now == null || now.equals(known)) continue;
                stamps.put(g.file(), now);
                if (known == null) continue; // zum ersten Mal gesehen
                try {
                    changed.add(ProjectGroup.load(g.file()));
                } catch (IOException e) {
                    LOG.log(Level.INFO, "Projektgruppe nach Aenderung nicht lesbar: " + g.file(), e);
                }
            }
            return changed;
        }, changed -> {
            checking = false;
            for (ProjectGroup g : changed) if (byFile(g.file()).isPresent() && !byFile(g.file()).get().equals(g)) replace(g);
        }, t -> checking = false);
    }

    public Runnable onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void replace(ProjectGroup g) {
        List<ProjectGroup> now = new ArrayList<>(current);
        int at = -1;
        for (int i = 0; i < now.size(); i++) if (now.get(i).file().equals(g.file())) at = i;
        if (at >= 0) now.set(at, g);
        else now.add(g);
        store(now);
    }

    private void store(List<ProjectGroup> now) {
        current = List.copyOf(now);
        List<String> files = now.stream().map(g -> g.file().toString()).toList();
        settings.updateQuietly(s -> {
            s.files.groups.clear();
            s.files.groups.addAll(files);
        });
        listeners.forEach(Runnable::run);
    }
}
