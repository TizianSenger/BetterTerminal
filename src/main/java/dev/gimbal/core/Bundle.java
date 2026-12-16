package dev.gimbal.core;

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
        Path dev = Path.of(".cache", "bundle").toAbsolutePath();
        return Files.isDirectory(dev) ? Optional.of(dev) : Optional.empty();
    }

    public static Optional<Path> resolve(String... parts) {
        return dir().map(d -> d.resolve(String.join("/", parts))).filter(Files::exists);
    }
}
