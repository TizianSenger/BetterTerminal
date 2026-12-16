package dev.nox.core;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Ablageorte der App. {@code NOX_HOME} ueberschreibt den Standard {@code ~/.nox}. */
public record AppDirs(Path root) {

    public static AppDirs standard() {
        String override = System.getProperty("nox.home", System.getenv("NOX_HOME"));
        Path root = override != null && !override.isBlank()
                ? Path.of(override)
                : Path.of(System.getProperty("user.home"), ".nox");
        return new AppDirs(root).ensure();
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
    public Path themes() { return root.resolve("themes"); }
    public Path languages() { return root.resolve("languages"); }
}
