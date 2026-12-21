package dev.gimbal.core;

import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Ordner mit mitgelieferten Werkzeugen (Java-Sprachserver, Node, weitere Sprachserver). Im fertigen Paket setzt
 * der Starter {@code gimbal.bundle}; beim Entwickeln gilt {@code .cache/bundle} aus scripts/fetch-bundle.ps1.
 */
public final class Bundle {
    private Bundle() {}

    public static Optional<Path> dir() {
        String configured = System.getProperty("gimbal.bundle", "");
        if (!configured.isBlank()) return Optional.of(Path.of(configured));
        Path here = Path.of("").toAbsolutePath();
        return project(here).or(() -> classes().flatMap(Bundle::project));
    }

    /** Der Ordner der Werkzeuge im naechsten Projektordner darueber; die IDE startet nicht immer im Projekt selbst. */
    static Optional<Path> project(Path start) {
        for (Path p = start; p != null; p = p.getParent()) {
            Path bundle = p.resolve(".cache").resolve("bundle");
            if (Files.isRegularFile(p.resolve("pom.xml")) && Files.isDirectory(bundle)) return Optional.of(bundle);
        }
        return Optional.empty();
    }

    /** Wo die uebersetzten Klassen liegen, etwa target/classes im Projekt. */
    private static Optional<Path> classes() {
        try {
            return Optional.of(Path.of(Bundle.class.getProtectionDomain().getCodeSource().getLocation().toURI()));
        } catch (URISyntaxException | RuntimeException e) {
            return Optional.empty();
        }
    }

    public static Optional<Path> resolve(String... parts) {
        return dir().map(d -> d.resolve(String.join("/", parts))).filter(Files::exists);
    }
}
