package dev.gimbal.debug;

import dev.gimbal.core.Bundle;
import dev.gimbal.core.PathUtil;
import dev.gimbal.core.Texts;
import dev.gimbal.terminal.Installed;
import dev.gimbal.terminal.ShellProfile;
import dev.gimbal.terminal.ShellRegistry;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Wie ein Programm einer Sprache unter einem Debug-Adapter startet. Das Programm selbst laeuft immer in einem
 * Terminal, damit Ein- und Ausgabe dort bleiben; es wartet auf einem Port, bis Gimbal sich verbunden hat.
 *
 * @param language       Name fuer Meldungen, z. B. "Python"
 * @param adapterId      wie der Adapter sich in VS Code nennt
 * @param adapter        Adapter, den Gimbal selbst startet; leer = das Programm im Terminal ist selbst der Adapter
 * @param connectPort    hier lauscht der Adapter
 * @param connectSeconds so lange darf der Start dauern, bei Go etwa samt Uebersetzen
 * @param attach         Inhalt der Anfrage "attach", samt "request"
 * @param extensions     Dateien, deren Haltepunkte diese Sitzung bekommt
 * @param program        Befehlszeile im Terminal, Wort fuer Wort
 * @param directory      dort laeuft das Programm
 * @param stopAt         Funktionen, an denen das Programm immer haelt, etwa wenn eine Sprache unbehandelte Fehler nicht meldet
 */
record DapLaunch(String language, String adapterId, List<String> adapter, int connectPort, int connectSeconds,
                 Map<String, Object> attach, Set<String> extensions, List<String> program, Path directory, List<String> stopAt) {

    /** Was fehlt, samt Befehl zum Nachinstallieren; leer = von Hand. */
    static final class Missing extends IOException {
        final String install;

        Missing(String message, String install) {
            super(message);
            this.install = install;
        }
    }

    static final Set<String> PYTHON = Set.of("py", "pyw");
    static final Set<String> SCRIPT = Set.of("js", "mjs", "cjs", "ts", "mts", "cts");
    static final Set<String> GO = Set.of("go");
    static final Set<String> NATIVE = CompiledLaunch.NATIVE;
    static final Set<String> RUST = CompiledLaunch.RUST;
    static final Set<String> CSHARP = CompiledLaunch.CSHARP;
    static final Set<String> POWERSHELL = Set.of("ps1");
    /** Laeuft, wenn ein panic das Go-Programm beendet. */
    static final String PANIC = "runtime.fatalpanic";

    /** Kann Gimbal Dateien dieser Sprache (ID aus languages.json) debuggen? */
    static boolean supports(String languageId) {
        return Set.of("java", "python", "javascript", "typescript", "go", "c", "rust", "csharp", "powershell").contains(languageId);
    }

    static boolean debuggable(Path file) {
        String ext = extension(file);
        return "java".equals(ext) || PYTHON.contains(ext) || SCRIPT.contains(ext) || GO.contains(ext)
                || NATIVE.contains(ext) || RUST.contains(ext) || CSHARP.contains(ext) || POWERSHELL.contains(ext) || JvmLanguages.handles(file);
    }

    boolean handles(Path file) {
        return extensions.contains(extension(file));
    }

    static String extension(Path file) {
        String name = Texts.name(file);
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** Langsam (sucht Programme, startet ggf. eines zur Probe), also im Hintergrund aufrufen. */
    static DapLaunch forFile(Path file) throws IOException {
        String ext = extension(file);
        if (PYTHON.contains(ext)) return python(file);
        if (SCRIPT.contains(ext)) return script(file);
        if (GO.contains(ext)) return go(file);
        if (NATIVE.contains(ext)) return CompiledLaunch.nativeCode(file);
        if (RUST.contains(ext)) return CompiledLaunch.rust(file);
        if (CSHARP.contains(ext)) return CompiledLaunch.csharp(file);
        if (POWERSHELL.contains(ext)) return powershell(file);
        throw new Missing("Gimbal can't debug " + Texts.name(file) + " yet.", "");
    }

    /**
     * PowerShell ueber die PowerShell Editor Services. Sie laufen im Terminal als dessen Konsole: Dort steht die Ausgabe
     * des Skripts, und dort fragt {@code Read-Host}. Mit Gimbal sprechen sie ueber eine benannte Pipe, die
     * {@link PipeBridge} an einen Port haengt.
     */
    static DapLaunch powershell(Path file) throws IOException {
        Path pses = Bundle.resolve("debug", "pses").orElseThrow(() -> new Missing("PowerShell debugging is not part of this build of Gimbal.", ""));
        Path shell = powershellExe().orElseThrow(() -> new Missing("Debugging PowerShell needs PowerShell 7 (pwsh) in the PATH.",
                ShellRegistry.isWindows() ? "winget install --id Microsoft.PowerShell -e" : ""));
        Path folder = PathUtil.folderOf(file);
        Path temp = Files.createTempDirectory("gimbal-pses");
        Path session = temp.resolve("session.json");
        PipeBridge bridge = PipeBridge.start(session, java.time.Duration.ofSeconds(90));
        String start = "Import-Module " + psQuote(pses.resolve("PowerShellEditorServices").resolve("PowerShellEditorServices.psd1").toString())
                + "; Start-EditorServices -HostName Gimbal -HostProfileId Gimbal -HostVersion 1.0.0 -BundledModulesPath " + psQuote(pses.toString())
                + " -LogPath " + psQuote(temp.toString()) + " -SessionDetailsPath " + psQuote(session.toString())
                + " -FeatureFlags @() -AdditionalModules @() -DebugServiceOnly";
        List<String> program = List.of(shell.toString(), "-NoLogo", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", start);
        Map<String, Object> launch = new LinkedHashMap<>();
        launch.put("request", "launch");
        launch.put("name", "Gimbal");
        launch.put("script", file.toString());
        launch.put("cwd", folder.toString());
        launch.put("createTemporaryIntegratedConsole", false);
        return new DapLaunch("PowerShell", "PowerShell", List.of(), bridge.port(), 90, launch, POWERSHELL, program, folder, List.of());
    }

    /** PowerShell 7, sonst unter Windows die eingebaute 5.1. */
    static Optional<Path> powershellExe() {
        Optional<Path> pwsh = ShellRegistry.findOnPath(ShellRegistry.isWindows() ? "pwsh.exe" : "pwsh");
        if (pwsh.isPresent() || !ShellRegistry.isWindows()) return pwsh;
        Path builtIn = Path.of(System.getenv().getOrDefault("SystemRoot", "C:\\Windows"), "System32", "WindowsPowerShell", "v1.0", "powershell.exe");
        return Files.isRegularFile(builtIn) ? Optional.of(builtIn) : Optional.empty();
    }

    /** In einfachen Anfuehrungszeichen fuer PowerShell; ein Anfuehrungszeichen darin wird verdoppelt. */
    static String psQuote(String s) {
        return "'" + s.replace("'", "''") + "'";
    }

    /** Was nach dem Debuggen im Terminal das Programm beendet; leer = Strg+C genuegt. */
    String quit() {
        return POWERSHELL.equals(extensions) ? "exit" : "";
    }

    /** Befehlszeile fuer diese Shell. PowerShell braucht vor einem Programm in Anfuehrungszeichen ein "&". */
    String command(ShellProfile shell) {
        List<String> words = new ArrayList<>();
        for (String w : program) words.add(shell.quoteIfNeeded(w));
        String line = String.join(" ", words);
        return shell.kind() == ShellProfile.Kind.POWERSHELL && line.startsWith("'") ? "& " + line : line;
    }

    // ---------------------------------------------------------------- Python

    private static DapLaunch python(Path file) throws IOException {
        Path debugpy = Bundle.resolve("debug", "debugpy").orElseThrow(() -> new Missing("Python debugging is not part of this build of Gimbal.", ""));
        int port = freePort();
        List<String> program = new ArrayList<>(Installed.python(PathUtil.folderOf(file)));
        // Als Ordner gestartet, braucht debugpy nichts im Python des Nutzers
        program.addAll(List.of(debugpy.toString(), "--listen", DapSession.HOST + ":" + port, "--wait-for-client", file.toString()));
        Map<String, Object> attach = new LinkedHashMap<>();
        attach.put("request", "attach");
        attach.put("name", "Gimbal");
        attach.put("justMyCode", true);
        attach.put("connect", Map.of("host", DapSession.HOST, "port", port));
        return new DapLaunch("Python", "debugpy", List.of(), port, 60, attach, PYTHON, program, PathUtil.folderOf(file), List.of());
    }

    // ---------------------------------------------------------------- JavaScript und TypeScript

    private static DapLaunch script(Path file) throws IOException {
        Path server = Bundle.resolve("debug", "js-debug", "src", "dapDebugServer.js")
                .orElseThrow(() -> new Missing("JavaScript debugging is not part of this build of Gimbal.", ""));
        String exe = ShellRegistry.isWindows() ? "node.exe" : "node";
        Optional<Path> bundled = Bundle.resolve("node", exe);
        Optional<Path> own = ShellRegistry.findOnPath(exe);
        Path adapterNode = bundled.or(() -> own).orElseThrow(() -> new Missing("Node.js was not found. Install it from nodejs.org.", "winget install OpenJS.NodeJS.LTS"));
        int adapterPort = freePort();
        int port = freePort();
        // Das Node des Nutzers, wenn es eines gibt: Damit laeuft das Programm auch sonst
        String node = own.isPresent() ? "node" : adapterNode.toString();
        List<String> program = List.of(node, "--inspect-brk=" + DapSession.HOST + ":" + port, file.toString());
        Map<String, Object> attach = new LinkedHashMap<>();
        attach.put("request", "attach");
        attach.put("type", "pwa-node");
        attach.put("name", "Gimbal");
        attach.put("address", DapSession.HOST);
        attach.put("port", port);
        attach.put("continueOnAttach", true);
        attach.put("skipFiles", List.of("<node_internals>/**"));
        attach.put("cwd", PathUtil.folderOf(file).toString());
        return new DapLaunch(file.toString().endsWith("ts") ? "TypeScript" : "JavaScript", "pwa-node",
                List.of(adapterNode.toString(), server.toString(), String.valueOf(adapterPort), DapSession.HOST),
                adapterPort, 30, attach, SCRIPT, program, PathUtil.folderOf(file), List.of());
    }

    // ---------------------------------------------------------------- Go

    private static DapLaunch go(Path file) throws IOException {
        Path dlv = delve().orElseThrow(() -> new Missing("Debugging Go needs Delve.", "go install github.com/go-delve/delve/cmd/dlv@latest"));
        int port = freePort();
        Path folder = PathUtil.folderOf(file);
        boolean module = false;
        for (Path p = folder; p != null && !PathUtil.neverAProject(p); p = p.getParent()) {
            if (Files.isRegularFile(p.resolve("go.mod")) || Files.isRegularFile(p.resolve("go.work"))) module = true;
        }
        // Im Modul das ganze Paket des Ordners, sonst nur die eine Datei
        List<String> program = List.of(dlv.toString(), "debug", "--headless", "--listen=" + DapSession.HOST + ":" + port,
                "--api-version=2", module ? "." : Texts.name(file));
        Map<String, Object> attach = new LinkedHashMap<>();
        attach.put("request", "attach");
        attach.put("name", "Gimbal");
        attach.put("mode", "remote");
        attach.put("stopOnEntry", false);
        // Unter Windows haelt Delve bei einem panic, den niemand abfaengt, nicht von selbst an
        return new DapLaunch("Go", "go", List.of(), port, 180, attach, GO, program, folder, List.of(PANIC));
    }

    /** dlv liegt nach "go install" in GOPATH/bin, und das steht oft nicht im PATH. */
    static Optional<Path> delve() {
        String exe = ShellRegistry.isWindows() ? "dlv.exe" : "dlv";
        Optional<Path> found = ShellRegistry.findOnPath(exe);
        if (found.isPresent()) return found;
        List<Path> bins = new ArrayList<>();
        String gopath = System.getenv("GOPATH");
        if (gopath != null) for (String p : gopath.split(java.io.File.pathSeparator)) if (!p.isBlank()) bins.add(Path.of(p, "bin"));
        bins.add(Path.of(System.getProperty("user.home"), "go", "bin"));
        return bins.stream().map(b -> b.resolve(exe)).filter(Files::isRegularFile).findFirst();
    }

    // ---------------------------------------------------------------- Hilfen

    /** Ein Port, der gerade frei ist. Zwischen Schliessen und Benutzen kann ihn jemand nehmen, das ist selten genug. */
    static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return s.getLocalPort();
        }
    }
}
