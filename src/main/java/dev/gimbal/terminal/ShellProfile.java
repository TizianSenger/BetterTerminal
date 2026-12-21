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

    /** BASH steht auch fuer zsh und fish unter Linux und Mac; sie lassen sich hier genauso bedienen. */
    public enum Kind { POWERSHELL, CMD, BASH, WSL, OTHER }

    /** Startbefehl fuer diesen Ordner. Einen Ordner in Linux muss WSL selbst oeffnen, Windows kann dort nichts starten. */
    public List<String> commandIn(Path dir) {
        if (!startsInsideLinux(dir)) return command;
        List<String> inside = new java.util.ArrayList<>(command);
        inside.addAll(List.of("--cd", linuxPath(dir.toString())));
        return inside;
    }

    public boolean startsInsideLinux(Path dir) {
        return kind == Kind.WSL && dir.toString().startsWith("\\\\");
    }

    /** {@code C:\x} heisst in WSL {@code /mnt/c/x}, {@code \\wsl.localhost\Ubuntu\home} dort {@code /home}. */
    static String linuxPath(String path) {
        String p = path.replace('\\', '/');
        if (p.matches("(?i)//(wsl\\.localhost|wsl\\$)/[^/]+.*")) return p.replaceFirst("(?i)^//[^/]+/[^/]+/?", "/");
        return p.matches("[A-Za-z]:(/.*)?") ? "/mnt/" + Character.toLowerCase(p.charAt(0)) + p.substring(2) : p;
    }

    /** Meldet diese Shell ihren Ordner und ob sie auf Eingabe wartet? */
    public boolean integrated() {
        return kind != Kind.OTHER;
    }

    /** Tasten, die eine angefangene Eingabezeile leeren. */
    public String clearLine() {
        return kind == Kind.BASH || kind == Kind.WSL ? "\u0005\u0015" : "\u001b";
    }

    public String cdCommand(Path dir) {
        return switch (kind) {
            case POWERSHELL -> "Set-Location -LiteralPath " + quote(dir.toString());
            case CMD -> "cd /d " + quote(dir.toString());
            case BASH, WSL, OTHER -> "cd " + quote(dir.toString());
        };
    }

    /** Pfad so maskieren, dass die Shell ihn als ein einziges Argument liest. */
    public String quote(String path) {
        return switch (kind) {
            // PowerShell behandelt auch typografische Anfuehrungszeichen als Begrenzer.
            case POWERSHELL -> "'" + path.replaceAll("(['\u2018\u2019\u201a\u201b])", "$1$1") + "'";
            case CMD -> "\"" + path + "\"";
            case WSL -> "'" + linuxPath(path).replace("'", "'\\''") + "'";
            case BASH, OTHER -> "'" + path.replace('\\', '/').replace("'", "'\\''") + "'";
        };
    }

    /** Wie {@link #quote}, aber nur wenn noetig. */
    public String quoteIfNeeded(String path) {
        boolean plain = path.matches("[\\p{L}\\p{N}_./:\\\\-]+") && (kind != Kind.BASH && kind != Kind.WSL || path.indexOf('\\') < 0);
        return plain ? path : quote(path);
    }
}
