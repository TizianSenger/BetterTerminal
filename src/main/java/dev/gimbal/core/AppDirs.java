package dev.gimbal.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/** Ablageorte der App. {@code GIMBAL_HOME} ueberschreibt den Standard {@code ~/.gimbal}. */
public record AppDirs(Path root) {

    public static AppDirs standard() {
        String override = System.getProperty("gimbal.home", System.getenv("GIMBAL_HOME"));
        Path root = override != null && !override.isBlank()
                ? Path.of(override)
                : Path.of(System.getProperty("user.home"), ".gimbal");
        if (override == null || override.isBlank()) moveFromOldName(root);
        return new AppDirs(root).ensure();
    }

    /** Bis Dezember 2026 hiess die App Nox und legte alles in ~/.nox ab. Einmal kopieren, das Original bleibt. */
    public static void moveFromOldName(Path root) {
        Path old = root.resolveSibling(".nox");
        if (Files.exists(root) || !Files.isDirectory(old)) return;
        try (Stream<Path> files = Files.walk(old)) {
            for (Path p : files.toList()) {
                Path target = root.resolve(old.relativize(p).toString());
                if (Files.isDirectory(p)) Files.createDirectories(target);
                else Files.copy(p, target);
            }
        } catch (IOException e) {
            Logger.getLogger(AppDirs.class.getName()).log(Level.WARNING, "Alte Einstellungen nicht uebernommen", e);
        }
    }

    public AppDirs ensure() {
        try {
            Files.createDirectories(themes());
            Files.createDirectories(languages());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return this;
    }

    public Path settingsFile() { return root.resolve("settings.json"); }
    public Path historyFile() { return root.resolve("directories.json"); }
    public Path tabsFile() { return root.resolve("tabs.json"); }
    public Path drafts() { return root.resolve("drafts"); }
    public Path logs() { return root.resolve("logs"); }
    public Path themes() { return root.resolve("themes"); }
    public Path languages() { return root.resolve("languages"); }
}
