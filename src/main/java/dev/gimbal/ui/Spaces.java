package dev.gimbal.ui;

import dev.gimbal.core.ProjectGroup;
import dev.gimbal.core.ProjectGroups;
import dev.gimbal.run.ProjectDetector;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Ordnet Tabs automatisch Projekten zu, den Spaces. Ein Space ist ein Git-Repository oder, ohne Git, ein Ordner mit
 * Projektdatei (pom.xml, package.json ...). Was zu keinem Projekt gehoert, liegt im Home-Space. Tabs ohne Ordner wie
 * Startseite und Einstellungen gehoeren ueberall hin.
 */
public final class Spaces {
    /** Der Space fuer alles ausserhalb von Projekten. */
    public static final Path HOME = Path.of("");

    /** Gemerkte Zuordnung: Ordner werden nur beim Oeffnen und nach cd neu geprueft, nicht bei jedem Zeichnen. */
    private final Map<GimbalTab, Path> spaceOf = new HashMap<>();

    /** Space des Tabs; null = gilt in allen Spaces. */
    Path of(GimbalTab tab) {
        return spaceOf.get(tab);
    }

    /** Ordnet den Tab (neu) zu. @return true, wenn sich sein Space geaendert hat */
    boolean assign(GimbalTab tab) {
        Path before = spaceOf.get(tab);
        Optional<Path> dir = tab.directory();
        Path now = dir.isEmpty() && !(tab instanceof FileTab) ? null : dir.map(Spaces::rootOf).orElse(HOME);
        if (now == null) spaceOf.remove(tab);
        else spaceOf.put(tab, now);
        return !Objects.equals(before, now);
    }

    void forget(GimbalTab tab) {
        spaceOf.remove(tab);
    }

    /** Ob der Tab im Space zu sehen ist. */
    boolean shows(GimbalTab tab, Path space) {
        Path own = spaceOf.get(tab);
        return own == null || own.equals(space);
    }

    /** Alle Spaces mit Tabs, in der Reihenfolge ihres ersten Tabs; Home immer zuerst. */
    List<Path> all(List<GimbalTab> tabs) {
        Set<Path> order = new LinkedHashSet<>();
        order.add(HOME);
        for (GimbalTab t : tabs) {
            Path s = spaceOf.get(t);
            if (s != null) order.add(s);
        }
        return new ArrayList<>(order);
    }

    /** Offene Projektgruppe (ihre Datei ist der Schluessel), sonst Git-Repository, sonst Projektordner, sonst Home. */
    public static Path rootOf(Path dir) {
        if (dir == null) return HOME;
        Optional<ProjectGroup> group = ProjectGroups.containing(dir);
        if (group.isPresent()) return group.get().file();
        for (Path p = dir; p != null; p = p.getParent()) {
            if (Files.exists(p.resolve(".git"))) return p;
        }
        return ProjectDetector.detect(dir).map(ProjectDetector.Project::root).orElse(HOME);
    }

    public static String name(Path space) {
        if (space == null || HOME.equals(space)) return "Home";
        Optional<ProjectGroup> group = ProjectGroups.byFile(space);
        if (group.isPresent()) return group.get().name();
        Path n = space.getFileName();
        return n == null ? space.toString() : n.toString();
    }

    /** Zwei Buchstaben fuer die Kachel: "demo-app" wird "DA", "gimbal" wird "GI". */
    public static String initials(String name) {
        String[] parts = name.replaceAll("([a-z])([A-Z])", "$1 $2").split("[^\\p{L}\\p{N}]+");
        StringBuilder s = new StringBuilder();
        for (String p : parts) {
            if (!p.isEmpty() && s.length() < 2) s.append(p.charAt(0));
        }
        if (s.length() < 2 && !parts[0].isEmpty()) s = new StringBuilder(parts[0].substring(0, Math.min(2, parts[0].length())));
        return s.toString().toUpperCase(java.util.Locale.ROOT);
    }
}
