package dev.gimbal.terminal;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Eine startbare Shell.
 *
 * @param env zusaetzliche Umgebungsvariablen
 */
public record ShellProfile(String id, String name, String icon, Kind kind, List<String> command, Map<String, String> env) {

    public enum Kind { POWERSHELL, CMD, BASH, OTHER }

    /** Meldet diese Shell ihren Ordner und ob sie auf Eingabe wartet? */
    public boolean integrated() {
        return kind != Kind.OTHER;
    }

    /** Tasten, die eine angefangene Eingabezeile leeren. */
    public String clearLine() {
        return kind == Kind.BASH ? "\u0005\u0015" : "\u001b";
    }

    public String cdCommand(Path dir) {
        return switch (kind) {
            case POWERSHELL -> "Set-Location -LiteralPath " + quote(dir.toString());
            case CMD -> "cd /d " + quote(dir.toString());
            case BASH, OTHER -> "cd " + quote(dir.toString());
        };
    }

    /** Pfad so maskieren, dass die Shell ihn als ein einziges Argument liest. */
    public String quote(String path) {
        return switch (kind) {
            // PowerShell behandelt auch typografische Anfuehrungszeichen als Begrenzer.
            case POWERSHELL -> "'" + path.replaceAll("(['\u2018\u2019\u201a\u201b])", "$1$1") + "'";
            case CMD -> "\"" + path + "\"";
            case BASH, OTHER -> "'" + path.replace('\\', '/').replace("'", "'\\''") + "'";
        };
    }

    /** Wie {@link #quote}, aber nur wenn noetig. */
    public String quoteIfNeeded(String path) {
        boolean plain = path.matches("[\\p{L}\\p{N}_./:\\\\-]+") && (kind != Kind.BASH || path.indexOf('\\') < 0);
        return plain ? path : quote(path);
    }
}
