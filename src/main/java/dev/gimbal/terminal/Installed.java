package dev.gimbal.terminal;

import dev.gimbal.core.PathUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Prueft vor dem Starten, ob das Programm einer Befehlszeile wirklich da ist. Sonst sieht man nur eine
 * Fehlermeldung der Shell, unter Windows bei Python sogar nur einen Hinweis auf den Microsoft Store.
 * Langsam (startet ggf. einen Prozess), also nicht auf dem JavaFX-Thread aufrufen.
 */
public final class Installed {
    /** Was die Shell selbst kann oder was relativ zum Ordner liegt, wird nicht geprueft. */
    private static final Set<String> BUILTINS = Set.of("cmd", "start", "echo", "cd", "set", "call");
    private static final Set<String> FOUND = ConcurrentHashMap.newKeySet();

    private Installed() {}

    /** Hinweis fuer den Nutzer, wenn das erste Programm der Zeile fehlt; leer, wenn alles passt. */
    public static Optional<String> problem(String commandLine) {
        String program = program(commandLine);
        if (program.isEmpty() || FOUND.contains(program)) return Optional.empty();
        if (!onPath(program)) {
            return Optional.of(isPython(program) ? pythonHint() : "“" + program + "” was not found. Install it or add its folder to PATH.");
        }
        // Unter Windows liegt python.exe oft nur als Platzhalter vor, der auf den Store verweist
        if (ShellRegistry.isWindows() && isPython(program) && !answers(program)) return Optional.of(pythonHint());
        FOUND.add(program);
        return Optional.empty();
    }

    /**
     * Das Python der virtuellen Umgebung ({@code .venv}, {@code venv}, {@code env}) im Ordner oder darueber, sonst das
     * des Rechners. Unter Windows ist "python" oft nur der Verweis auf den Store, der Starter "py" aber echt.
     *
     * @throws IOException mit einem Hinweis fuer den Nutzer, wenn es keines gibt
     */
    public static List<String> python(Path folder) throws IOException {
        boolean windows = ShellRegistry.isWindows();
        for (Path p = folder; p != null && !PathUtil.neverAProject(p); p = p.getParent()) {
            for (String env : new String[]{".venv", "venv", "env"}) {
                Path exe = p.resolve(env).resolve(windows ? "Scripts/python.exe" : "bin/python");
                if (Files.isRegularFile(exe)) return List.of(exe.toString());
            }
        }
        String plain = windows ? "python" : "python3";
        Optional<String> problem = problem(plain);
        if (problem.isEmpty()) return List.of(plain);
        if (windows && ShellRegistry.findOnPath("py.exe").isPresent()) return List.of("py", "-3");
        throw new IOException(problem.get());
    }

    /** Erstes Wort der Zeile, ohne PowerShell-Aufrufoperator; leer fuer Eingebautes und lokale Pfade. */
    static String program(String commandLine) {
        String line = commandLine == null ? "" : commandLine.strip();
        if (line.startsWith("& ")) return "";
        int space = line.indexOf(' ');
        String first = (space < 0 ? line : line.substring(0, space)).replace("\"", "").replace("'", "");
        if (first.isEmpty() || first.startsWith(".") || first.contains("/") || first.contains("\\")
                || BUILTINS.contains(first.toLowerCase(Locale.ROOT))) {
            return "";
        }
        return first;
    }

    private static boolean onPath(String program) {
        if (!ShellRegistry.isWindows()) return ShellRegistry.findOnPath(program).isPresent();
        String lower = program.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".exe") || lower.endsWith(".cmd") || lower.endsWith(".bat")) return ShellRegistry.findOnPath(program).isPresent();
        for (String ext : new String[]{".exe", ".cmd", ".bat", ".com"}) {
            if (ShellRegistry.findOnPath(program + ext).isPresent()) return true;
        }
        return false;
    }

    private static boolean isPython(String program) {
        String p = program.toLowerCase(Locale.ROOT).replace(".exe", "");
        return "python".equals(p) || "python3".equals(p);
    }

    /** Laeuft "programm --version" ohne Fehler durch? */
    private static boolean answers(String program) {
        try {
            Process p = new ProcessBuilder(program, "--version").redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            p.getOutputStream().close(); // der Platzhalter soll nicht auf Eingaben warten
            if (!p.waitFor(8, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return false;
            }
            return p.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static String pythonHint() {
        return "Python is not installed. Windows only has a placeholder that points to the Microsoft Store. "
                + "Install Python from python.org, or run: winget install Python.Python.3.13";
    }
}
