package dev.gimbal.theme;

import dev.gimbal.core.Json;
import dev.gimbal.core.SettingsStore;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.scene.Scene;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Kennt alle Themes und haelt das aktive. */
public final class ThemeManager {
    private static final Logger LOG = Logger.getLogger(ThemeManager.class.getName());
    private static final String[] BUILT_IN = {
            "gimbal-ink", "gimbal-dark", "gimbal-light", "gimbal-midnight", "aurora", "ember", "graphite", "sakura", "daylight", "paper"};
    private static final String BASE_CSS =
            ThemeManager.class.getResource("/dev/gimbal/css/gimbal.css").toExternalForm();

    private final Map<String, Theme> themes = new LinkedHashMap<>();
    private final ReadOnlyObjectWrapper<Theme> current = new ReadOnlyObjectWrapper<>();

    public ThemeManager(SettingsStore settings, Path userThemes) {
        for (String id : BUILT_IN) {
            try (InputStream in = ThemeManager.class.getResourceAsStream("/dev/gimbal/themes/" + id + ".json")) {
                register(Json.MAPPER.readValue(in, Theme.class));
            } catch (IOException e) {
                throw new IllegalStateException("Eingebautes Theme fehlt: " + id, e);
            }
        }
        loadUserThemes(userThemes);
        select(settings.get().appearance.theme);
        settings.onChange(s -> select(s.appearance.theme));
    }

    public void register(Theme theme) {
        if (theme == null) throw new IllegalArgumentException("empty theme");
        themes.put(theme.validated().id(), theme);
    }

    public void loadUserThemes(Path dir) {
        if (!Files.isDirectory(dir)) return;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.json")) {
            for (Path f : files) {
                try {
                    register(Json.MAPPER.readValue(f.toFile(), Theme.class));
                } catch (IOException | IllegalArgumentException e) {
                    LOG.log(Level.WARNING, "Theme uebersprungen: " + f, e);
                }
            }
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Theme-Ordner nicht lesbar", e);
        }
    }

    public Collection<Theme> all() {
        return themes.values();
    }

    public Theme current() {
        return current.get();
    }

    public ReadOnlyObjectProperty<Theme> currentProperty() {
        return current.getReadOnlyProperty();
    }

    private void select(String id) {
        Theme t = themes.getOrDefault(id, themes.get(BUILT_IN[0]));
        if (t != current.get()) current.set(t);
    }

    /** Haelt die Stylesheets der Szene auf dem aktiven Theme. Popups erben sie. */
    public void attach(Scene scene) {
        scene.getStylesheets().setAll(BASE_CSS, dataUri(current()));
        scene.getProperties().put(Theme.class, current());
        current.addListener((o, a, b) -> {
            scene.getStylesheets().setAll(BASE_CSS, dataUri(b));
            scene.getProperties().put(Theme.class, b);
        });
    }

    private static String dataUri(Theme t) {
        return "data:text/css;base64,"
                + Base64.getEncoder().encodeToString(t.toCss().getBytes(StandardCharsets.UTF_8));
    }
}
