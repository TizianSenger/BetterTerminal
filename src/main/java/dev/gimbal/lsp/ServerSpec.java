package dev.gimbal.lsp;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Beschreibt einen Sprachserver. Gebaut ueber {@link #of}, dann nur das angeben, was vom Ueblichen abweicht.
 *
 * @param languages   IDs aus languages.json
 * @param rootMarkers Dateien, die einen Projektordner kennzeichnen, z. B. pom.xml oder *.sln
 * @param installHint Befehl oder Erklaerung, falls der Server fehlt
 * @param runsProject true, wenn beim Analysieren Code aus dem Projekt laufen kann; dann fragt Gimbal vorher
 * @param command     Startbefehl fuer einen Projektordner; leer = nicht installiert
 * @param options     initializationOptions
 * @param settings    Antworten auf workspace/configuration, nach Abschnitt, z. B. "python"
 */
public record ServerSpec(String id, String name, Set<String> languages, List<String> rootMarkers, String installHint,
                         boolean runsProject, Function<Path, Optional<List<String>>> command,
                         Function<Path, Map<String, Object>> options, Function<Path, Map<String, Object>> settings) {

    public static ServerSpec of(String id, String name, Set<String> languages, Function<Path, Optional<List<String>>> command) {
        return new ServerSpec(id, name, languages, List.of(), "", true, command, root -> Map.of(), root -> Map.of());
    }

    public ServerSpec roots(String... markers) {
        return new ServerSpec(id, name, languages, List.of(markers), installHint, runsProject, command, options, settings);
    }

    public ServerSpec install(String hint) {
        return new ServerSpec(id, name, languages, rootMarkers, hint, runsProject, command, options, settings);
    }

    /** Liest Dateien nur und fuehrt nichts aus dem Projekt aus. */
    public ServerSpec readsOnly() {
        return new ServerSpec(id, name, languages, rootMarkers, installHint, false, command, options, settings);
    }

    public ServerSpec options(Function<Path, Map<String, Object>> o) {
        return new ServerSpec(id, name, languages, rootMarkers, installHint, runsProject, command, o, settings);
    }

    public ServerSpec settings(Function<Path, Map<String, Object>> s) {
        return new ServerSpec(id, name, languages, rootMarkers, installHint, runsProject, command, options, s);
    }
}
