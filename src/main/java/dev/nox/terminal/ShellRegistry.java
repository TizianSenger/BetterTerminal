package dev.nox.terminal;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;
import dev.nox.terminal.ShellProfile.Kind;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Findet installierte Shells und richtet ihre Integration ein. */
public final class ShellRegistry {

    /**
     * Haengt sich vor die vorhandene prompt-Funktion (auch oh-my-posh und Co.) und meldet
     * Exit-Code und Ordner per OSC 1341. Ohne doppelte Anfuehrungszeichen, weil es als Argument uebergeben wird.
     */
    static final String POWERSHELL_INIT = String.join(" ",
            "$global:__NoxPrompt = $function:prompt;",
            "function global:prompt {",
            "$ok = $?; $code = $global:LASTEXITCODE;",
            "$st = if ($ok) { 0 } elseif ($code) { $code } else { 1 };",
            "$text = -join (& $global:__NoxPrompt);",
            "$global:LASTEXITCODE = $code;",
            "$dir = $executionContext.SessionState.Path.CurrentFileSystemLocation.ProviderPath;",
            "('{0}]1341;nox-prompt;{1};{2}{3}' -f [char]27, $st, $dir, [char]7) + $text",
            "}");

    static final String BASH_PROMPT_COMMAND =
            "printf '\\033]1341;nox-prompt;%s;%s\\007' \"$?\" \"$(pwd -W 2>/dev/null || pwd)\"";

    private final Map<String, ShellProfile> profiles = new LinkedHashMap<>();

    public void register(ShellProfile p) {
        profiles.put(p.id(), p);
    }

    public List<ShellProfile> all() {
        return List.copyOf(profiles.values());
    }

    /** Gewuenschtes Profil oder das erste gefundene. */
    public ShellProfile resolve(String id) {
        ShellProfile p = profiles.get(id);
        return p != null ? p : profiles.values().iterator().next();
    }

    public void detect() {
        if (!isWindows()) {
            String shell = Optional.ofNullable(System.getenv("SHELL")).orElse("/bin/sh");
            Kind kind = shell.endsWith("bash") ? Kind.BASH : Kind.OTHER;
            register(new ShellProfile("shell", Path.of(shell).getFileName().toString(), "fth-terminal", kind,
                    List.of(shell, "-l"), kind == Kind.BASH ? Map.of("PROMPT_COMMAND", BASH_PROMPT_COMMAND) : Map.of()));
            return;
        }
        findOnPath("pwsh.exe").ifPresent(p -> register(powershell("pwsh", "PowerShell 7", p)));
        Path system = Path.of(System.getenv().getOrDefault("SystemRoot", "C:\\Windows"), "System32");
        Path ps = system.resolve("WindowsPowerShell\\v1.0\\powershell.exe");
        if (Files.exists(ps)) register(powershell("powershell", "Windows PowerShell", ps));

        gitBash().ifPresent(p -> register(new ShellProfile("gitbash", "Git Bash", "fth-git-branch", Kind.BASH,
                List.of(p.toString(), "--login", "-i"),
                Map.of("PROMPT_COMMAND", BASH_PROMPT_COMMAND, "CHERE_INVOKING", "1", "MSYSTEM", "MINGW64"))));

        String oldPrompt = System.getenv().getOrDefault("PROMPT", "$P$G");
        register(new ShellProfile("cmd", "Eingabeaufforderung", "fth-hash", Kind.CMD,
                List.of(system.resolve("cmd.exe").toString()),
                Map.of("PROMPT", "$e]1341;nox-prompt;0;$P$e\\" + oldPrompt)));

        for (String distro : wslDistros()) {
            register(new ShellProfile("wsl-" + distro, distro + " (WSL)", "fth-box", Kind.OTHER,
                    List.of(system.resolve("wsl.exe").toString(), "-d", distro), Map.of()));
        }
    }

    private static ShellProfile powershell(String id, String name, Path exe) {
        return new ShellProfile(id, name, "fth-terminal", Kind.POWERSHELL,
                List.of(exe.toString(), "-NoLogo", "-NoExit", "-Command", POWERSHELL_INIT), Map.of());
    }

    private static Optional<Path> gitBash() {
        List<Path> candidates = new ArrayList<>();
        findOnPath("git.exe").ifPresent(git -> {
            Path root = git.getParent() == null ? null : git.getParent().getParent();
            if (root != null) {
                candidates.add(root.resolve("bin\\bash.exe"));
                if (root.getParent() != null) candidates.add(root.getParent().resolve("bin\\bash.exe"));
            }
        });
        for (String var : new String[]{"ProgramFiles", "LOCALAPPDATA"}) {
            String base = System.getenv(var);
            if (base == null) continue;
            candidates.add(Path.of(base, "Git", "bin", "bash.exe"));
            candidates.add(Path.of(base, "Programs", "Git", "bin", "bash.exe"));
        }
        return candidates.stream().filter(Files::exists).findFirst();
    }

    /** Aus der Registry gelesen, weil der Aufruf von wsl.exe ohne installiertes WSL nachfragen kann. */
    private static List<String> wslDistros() {
        String key = "Software\\Microsoft\\Windows\\CurrentVersion\\Lxss";
        List<String> names = new ArrayList<>();
        try {
            if (!Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, key)) return names;
            for (String sub : Advapi32Util.registryGetKeys(WinReg.HKEY_CURRENT_USER, key)) {
                String path = key + "\\" + sub;
                if (Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, path, "DistributionName")) {
                    names.add(Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, path, "DistributionName"));
                }
            }
        } catch (RuntimeException e) {
            return names;
        }
        names.removeIf(n -> n.startsWith("docker-desktop"));
        return names;
    }

    public static Optional<Path> findOnPath(String exe) {
        for (String dir : System.getenv().getOrDefault("PATH", "").split(File.pathSeparator)) {
            if (dir.isBlank()) continue;
            try {
                Path p = Path.of(dir.replace("\"", ""), exe);
                if (Files.isRegularFile(p)) return Optional.of(p);
            } catch (RuntimeException ignored) {
                // kaputter PATH-Eintrag
            }
        }
        return Optional.empty();
    }

    public static boolean isWindows() {
        return System.getProperty("os.name").startsWith("Windows");
    }
}
