package dev.gimbal.terminal;

import java.time.Duration;
import java.util.List;

/**
 * Ergebnis eines Befehls im Terminal, soweit es fuer die Fehlerliste interessant ist.
 *
 * @param command    die eingegebene Zeile
 * @param fromEditor true, wenn der Lauf mit F5 gestartet wurde
 */
public record RunResult(String command, int exitCode, Duration duration, boolean fromEditor,
                        List<OutputLocations.Location> locations) {
}
