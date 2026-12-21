package dev.gimbal.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/** Laedt, speichert und verteilt {@link Settings}. Nur vom JavaFX-Thread aus benutzen. */
public final class SettingsStore {
    /** Anordnung der Startseite bis Version 4. */
    private static final String OLD_HOME = "weather42 clock22 week42 terminals22 repos42 folders22 todo23 notes23 system22";
    private static final Logger LOG = Logger.getLogger(SettingsStore.class.getName());

    private final Path file;
    private final List<Consumer<Settings>> listeners = new CopyOnWriteArrayList<>();
    private final Settings settings;
    /** Was noch auf die Platte muss; null = nichts. Ein Schieberegler aendert viele Male in der Sekunde. */
    private final java.util.concurrent.atomic.AtomicReference<byte[]> pending = new java.util.concurrent.atomic.AtomicReference<>();
    private final Object writing = new Object();
    private static final long SAVE_DELAY_MS = 300;
    private static final java.util.concurrent.ScheduledExecutorService WRITER = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("gimbal-settings").factory());

    public SettingsStore(Path file) {
        this.file = file;
        this.settings = load();
    }

    public Settings get() {
        return settings;
    }

    /** Aendern, speichern, alle Zuhoerer informieren. */
    public void update(Consumer<Settings> change) {
        change.accept(settings);
        save();
        listeners.forEach(l -> l.accept(settings));
    }

    /** Aendern und speichern, ohne Zuhoerer zu informieren (z. B. Fenstergroesse). */
    public void updateQuietly(Consumer<Settings> change) {
        change.accept(settings);
        save();
    }

    /** Zurueck auf die Standardwerte; der alte Stand bleibt als settings.json.before-reset liegen. */
    public void reset() {
        save();
        flush();
        keepCopy(".before-reset");
        update(Settings::resetToDefaults);
    }

    /** Registriert einen Zuhoerer. Der Rueckgabewert meldet ihn wieder ab. */
    public Runnable onChange(Consumer<Settings> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private Settings load() {
        if (!Files.exists(file)) return new Settings();
        try {
            com.fasterxml.jackson.databind.JsonNode json = Json.MAPPER.readTree(file.toFile());
            Settings s = Json.MAPPER.treeToValue(json, Settings.class);
            if (s != null && !json.has("version")) s.version = 1;
            return sanitize(s);
        } catch (IOException e) {
            LOG.warning("settings.json ist nicht lesbar, Standardwerte werden benutzt: " + e.getMessage());
            keepCopy(".broken");
            return new Settings();
        }
    }

    /** Eine Kopie bleibt daneben liegen, damit von Hand Geaendertes nicht verloren geht. */
    private void keepCopy(String ending) {
        try {
            Files.copy(file, file.resolveSibling(file.getFileName() + ending), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Sicherungskopie fehlgeschlagen", e);
        }
    }

    /** Ein "null" oder Unsinnswert in einer von Hand bearbeiteten Datei soll die App nicht abstuerzen lassen. */
    private static Settings sanitize(Settings s) {
        Settings d = new Settings();
        if (s == null) return d;
        migrate(s);
        if (s.appearance == null) s.appearance = d.appearance;
        if (s.appearance.theme == null) s.appearance.theme = d.appearance.theme;
        if (s.terminal == null) s.terminal = d.terminal;
        if (s.terminal.fontFamily == null) s.terminal.fontFamily = d.terminal.fontFamily;
        if (s.terminal.cursorStyle == null) s.terminal.cursorStyle = d.terminal.cursorStyle;
        if (s.terminal.defaultShell == null) s.terminal.defaultShell = "";
        if (s.terminal.startDirectory == null) s.terminal.startDirectory = "";
        s.terminal.fontSize = clamp(s.terminal.fontSize, 6, 48);
        s.terminal.lineHeight = clamp(s.terminal.lineHeight, 1, 2);
        s.terminal.scrollback = (int) clamp(s.terminal.scrollback, 100, 200_000);
        if (s.editor == null) s.editor = d.editor;
        s.editor.fontSize = clamp(s.editor.fontSize, 6, 48);
        s.editor.tabSize = (int) clamp(s.editor.tabSize, 1, 8);
        if (s.editor.markdownMode == null) s.editor.markdownMode = d.editor.markdownMode;
        if (s.git == null) s.git = d.git;
        if (s.git.promptStyle == null) s.git.promptStyle = d.git.promptStyle;
        if (s.git.segmentOrder == null) s.git.segmentOrder = d.git.segmentOrder;
        if (s.git.hiddenSegments == null) s.git.hiddenSegments = d.git.hiddenSegments;
        s.git.autoFetchMinutes = (int) clamp(s.git.autoFetchMinutes, 1, 240);
        s.git.refreshSeconds = (int) clamp(s.git.refreshSeconds, 1, 120);
        if (s.lsp == null) s.lsp = d.lsp;
        if (s.lsp.javaHome == null) s.lsp.javaHome = "";
        if (s.lsp.dismissed == null) s.lsp.dismissed = d.lsp.dismissed;
        if (s.lsp.trusted == null) s.lsp.trusted = d.lsp.trusted;
        if (s.files == null) s.files = d.files;
        if (s.files.groups == null) s.files.groups = d.files.groups;
        s.files.groups.removeIf(java.util.Objects::isNull);
        if (s.weather == null) s.weather = d.weather;
        if (s.weather.city == null) s.weather.city = "";
        if (s.window == null) s.window = d.window;
        s.window.width = clamp(s.window.width, 480, 20_000);
        s.window.height = clamp(s.window.height, 360, 20_000);
        if (s.home == null) s.home = d.home;
        if (s.home.todos == null) s.home.todos = d.home.todos;
        s.home.todos.removeIf(t -> t == null || t.text == null);
        if (s.home.projectHues == null) s.home.projectHues = d.home.projectHues;
        s.home.projectHues.values().removeIf(Objects::isNull);
        if (s.home.tiles != null) {
            s.home.tiles.removeIf(t -> t == null || t.id == null);
            for (Settings.Tile t : s.home.tiles) {
                t.width = (int) clamp(t.width, 1, 8);
                t.height = (int) clamp(t.height, 1, 6);
                t.column = (int) clamp(t.column, -1, 8 - t.width);
                t.row = (int) clamp(t.row, -1, 200);
            }
        }
        if (s.companion == null) s.companion = d.companion;
        if (s.companion.color == null) s.companion.color = d.companion.color;
        s.companion.size = (int) clamp(s.companion.size, 80, 420);
        if (s.companion.sizes == null) s.companion.sizes = d.companion.sizes;
        s.companion.sizes.values().removeIf(Objects::isNull);
        if (s.logs == null) s.logs = d.logs;
        if (s.keybindings == null) s.keybindings = d.keybindings;
        s.keybindings.values().removeIf(Objects::isNull);
        return s;
    }

    /**
     * Einmalige Umstellungen. Version 2: neues Standard-Theme, wer bewusst ein anderes gewaehlt hatte, behaelt es.
     * Version 3: Die App heisst Gimbal statt Nox, die Theme-IDs wandern mit.
     * Version 4: Gimbal Ink loest Gimbal Dark als Standard ab.
     * Version 5: neue Startseite. Wer die alte Standard-Anordnung nie geaendert hat, bekommt die neue.
     * Version 6: Projekte und letzte Dateien sind Widgets. Eigene Anordnungen bekommen sie unter Wetter und Uhr dazu.
     */
    static void migrate(Settings s) {
        if (s.appearance != null && s.appearance.theme != null && s.appearance.theme.startsWith("nox-")) {
            s.appearance.theme = "gimbal-" + s.appearance.theme.substring(4);
        }
        if (s.version < 2 && s.appearance != null && "gimbal-midnight".equals(s.appearance.theme)) s.appearance.theme = "gimbal-dark";
        if (s.version < 4 && s.appearance != null && "gimbal-dark".equals(s.appearance.theme)) s.appearance.theme = "gimbal-ink";
        if (s.version < 5 && s.home != null && s.home.tiles != null && OLD_HOME.equals(s.home.tiles.stream()
                .map(t -> t.id + t.width + t.height).collect(Collectors.joining(" ")))) {
            s.home.tiles = null;
        }
        if (s.version < 6 && s.home != null && s.home.tiles != null) addProjects(s);
        s.version = Settings.VERSION;
    }

    private static void addProjects(Settings s) {
        List<Settings.Tile> all = new ArrayList<>(s.home.tiles);
        all.removeIf(t -> t == null || t.id == null);
        List<Settings.Tile> tiles = new ArrayList<>();
        boolean place = s.weather != null && s.weather.city != null && !s.weather.city.isBlank();
        // Das Wetter stand bisher auch ohne Widget oben auf der Seite
        if (!take("weather", all, tiles) && place) tiles.add(new Settings.Tile("weather", 4, 2));
        take("clock", all, tiles);
        if (!take("projects", all, tiles)) tiles.add(new Settings.Tile("projects", 4, 3));
        if (!take("files", all, tiles)) tiles.add(new Settings.Tile("files", 2, 3));
        tiles.addAll(all);
        s.home.tiles = tiles;
    }

    private static boolean take(String id, List<Settings.Tile> from, List<Settings.Tile> to) {
        List<Settings.Tile> found = from.stream().filter(t -> id.equals(t.id)).toList();
        from.removeAll(found);
        to.addAll(found);
        return !found.isEmpty();
    }

    private static double clamp(double v, double min, double max) {
        if (Double.isNaN(v)) return min;
        return Math.max(min, Math.min(max, v));
    }

    /** Merkt den Stand vor; geschrieben wird kurz darauf im Hintergrund, mehrere Aenderungen auf einmal. */
    private void save() {
        byte[] json;
        try {
            json = Json.MAPPER.writeValueAsBytes(settings);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Einstellungen konnten nicht umgewandelt werden", e);
            return;
        }
        if (pending.getAndSet(json) == null) WRITER.schedule(this::flush, SAVE_DELAY_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    /** Schreibt sofort, was noch aussteht. Beim Beenden aufrufen. */
    public void flush() {
        synchronized (writing) {
            byte[] json = pending.getAndSet(null);
            if (json == null) return;
            try {
                PathUtil.createParents(file);
                // Erst daneben schreiben, dann tauschen: Ein Absturz mittendrin hinterlaesst keine halbe Datei
                Path temp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.write(temp, json);
                try {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                LOG.log(Level.WARNING, "Einstellungen konnten nicht gespeichert werden", e);
            }
        }
    }
}
