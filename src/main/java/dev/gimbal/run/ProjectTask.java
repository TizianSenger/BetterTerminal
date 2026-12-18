package dev.gimbal.run;

import dev.gimbal.terminal.ShellProfile;

import java.nio.file.Path;

/**
 * Ein Befehl, den ein Projekt anbietet, z. B. {@code mvn test}.
 *
 * @param tool  Programm; {@code ./mvnw} meint ein Skript im Projektordner, das jede Shell anders aufruft
 * @param args  Argumente, so wie sie in jeder Shell gleich funktionieren
 * @param dir   Ordner, in dem der Befehl laeuft
 * @param words weitere Argumente, die jede Shell anders maskiert, etwa der Name eines einzelnen Tests
 */
public record ProjectTask(String name, Kind kind, String tool, String args, Path dir, java.util.List<String> words) {
    private static final java.util.Set<String> SCRIPT_SHIMS = java.util.Set.of("npm", "npx", "pnpm", "yarn");

    public enum Kind { RUN, BUILD, TEST, OTHER }

    public ProjectTask {
        words = java.util.List.copyOf(words);
    }

    public ProjectTask(String name, Kind kind, String tool, String args, Path dir) {
        this(name, kind, tool, args, dir, java.util.List.of());
    }

    /** Befehlszeile fuer die konkrete Shell. */
    public String command(ShellProfile shell) {
        String program = tool;
        // PowerShell nimmt sonst npm.ps1, und das verbietet die Ausfuehrungsrichtlinie auf vielen Firmenrechnern
        if (shell.kind() == ShellProfile.Kind.POWERSHELL && SCRIPT_SHIMS.contains(tool)) program = tool + ".cmd";
        if (tool.startsWith("./")) {
            String script = tool.substring(2);
            program = switch (shell.kind()) {
                case POWERSHELL -> ".\\" + script + ".cmd";
                case CMD -> script + ".cmd";
                default -> tool;
            };
            if ("gradlew".equals(script) && shell.kind() != ShellProfile.Kind.BASH && shell.kind() != ShellProfile.Kind.WSL && shell.kind() != ShellProfile.Kind.OTHER) {
                program = program.replace(".cmd", ".bat");
            }
        }
        if (!tool.startsWith("./") && (program.contains(" ") || program.contains("\\"))) {
            // Ein Pfad, etwa zum Python einer virtuellen Umgebung; PowerShell braucht davor ein "&"
            program = shell.quote(program);
            if (shell.kind() == ShellProfile.Kind.POWERSHELL) program = "& " + program;
        }
        StringBuilder line = new StringBuilder(program);
        if (!args.isEmpty()) line.append(' ').append(args);
        for (String w : words) line.append(' ').append(shell.quoteIfNeeded(w));
        return line.toString();
    }

    /** Fuer Listen: so, wie man es auf der Kommandozeile tippen wuerde. */
    public String display() {
        StringBuilder line = new StringBuilder(tool);
        if (!args.isEmpty()) line.append(' ').append(args);
        for (String w : words) line.append(' ').append(w.contains(" ") ? '"' + w + '"' : w);
        return line.toString();
    }
}
