package dev.nox.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Laedt, speichert und verteilt {@link Settings}. Nur vom JavaFX-Thread aus benutzen. */
public final class SettingsStore {
    private static final Logger LOG = Logger.getLogger(SettingsStore.class.getName());

    private final Path file;
    private final List<Consumer<Settings>> listeners = new CopyOnWriteArrayList<>();
    private final Settings settings;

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

    /** Registriert einen Zuhoerer. Der Rueckgabewert meldet ihn wieder ab. */
    public Runnable onChange(Consumer<Settings> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private Settings load() {
        if (!Files.exists(file)) return new Settings();
        try {
            return sanitize(Json.MAPPER.readValue(file.toFile(), Settings.class));
        } catch (IOException e) {
            LOG.warning("settings.json ist nicht lesbar, Standardwerte werden benutzt: " + e.getMessage());
            keepBrokenFile();
            return new Settings();
        }
    }

    /** Die kaputte Datei bleibt als .broken liegen, damit von Hand Geaendertes nicht verloren geht. */
    private void keepBrokenFile() {
        try {
            Files.copy(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Sicherungskopie fehlgeschlagen", e);
        }
    }

    /** Ein "null" oder Unsinnswert in einer von Hand bearbeiteten Datei soll die App nicht abstuerzen lassen. */
    private static Settings sanitize(Settings s) {
        Settings d = new Settings();
        if (s == null) return d;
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
        if (s.git == null) s.git = d.git;
        if (s.git.barStyle == null) s.git.barStyle = d.git.barStyle;
        if (s.git.barPosition == null) s.git.barPosition = d.git.barPosition;
        if (s.git.segmentOrder == null) s.git.segmentOrder = d.git.segmentOrder;
        if (s.git.hiddenSegments == null) s.git.hiddenSegments = d.git.hiddenSegments;
        s.git.autoFetchMinutes = (int) clamp(s.git.autoFetchMinutes, 1, 240);
        s.git.refreshSeconds = (int) clamp(s.git.refreshSeconds, 1, 120);
        if (s.files == null) s.files = d.files;
        if (s.weather == null) s.weather = d.weather;
        if (s.weather.city == null) s.weather.city = "";
        if (s.window == null) s.window = d.window;
        if (s.keybindings == null) s.keybindings = d.keybindings;
        return s;
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private void save() {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Json.MAPPER.writeValue(tmp.toFile(), settings);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Einstellungen konnten nicht gespeichert werden", e);
        }
    }
}
