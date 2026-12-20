package dev.gimbal.debug;

import com.fasterxml.jackson.databind.JsonNode;
import dev.gimbal.core.Bundle;
import dev.gimbal.core.Json;
import dev.gimbal.core.PathUtil;
import dev.gimbal.core.Texts;
import dev.gimbal.terminal.ShellRegistry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Sprachen, die vor dem Debuggen uebersetzt werden: C und C++ und Rust mit lldb-dap, C# mit netcoredbg. Gimbal
 * uebersetzt im Hintergrund; im Terminal laeuft danach der Adapter als Server und startet das Programm selbst
 * ("launch" statt "attach"), dessen Ein- und Ausgabe damit im Terminal bleiben.
 */
final class CompiledLaunch {
    static final Set<String> NATIVE = Set.of("c", "cpp", "cc", "cxx", "c++");
    static final Set<String> RUST = Set.of("rs");
    static final Set<String> CSHARP = Set.of("cs");
    /** Haltepunkte in Kopfdateien gehoeren mit in die Sitzung. */
    static final Set<String> HEADERS = Set.of("h", "hpp", "hh", "hxx");
    /** Laeuft, wenn ein panic das Rust-Programm beendet. */
    static final String RUST_PANIC = "rust_panic";
    /** llvm-mingw bringt clang und lldb-dap in einem Ordner mit. */
    static final String LLVM_INSTALL = "winget install MartinStorsjo.LLVM-MinGW.UCRT";
    /** So lange wartet lldb-dap nach dem Ende der Sitzung auf eine neue Verbindung, bevor es sich beendet. */
    static final int LINGER_SECONDS = 10;

    private CompiledLaunch() {
    }

    // ---------------------------------------------------------------- C und C++

    static DapLaunch nativeCode(Path file) throws IOException {
        boolean cpp = !"c".equals(DapLaunch.extension(file));
        List<String> names = cpp ? List.of("clang++", "g++") : List.of("clang", "gcc");
        Path compiler = names.stream().map(CompiledLaunch::exe).map(ShellRegistry::findOnPath).flatMap(Optional::stream).findFirst()
                .orElseThrow(() -> new DapLaunch.Missing("Debugging " + (cpp ? "C++" : "C") + " needs clang or gcc.", LLVM_INSTALL));
        Path dap = lldbDap(compiler.getParent())
                .orElseThrow(() -> new DapLaunch.Missing("Debugging " + (cpp ? "C++" : "C") + " needs lldb-dap, which comes with LLVM.", LLVM_INSTALL));
        Path out = Files.createTempDirectory("gimbal-debug").resolve(stem(file) + (ShellRegistry.isWindows() ? ".exe" : ""));
        Path folder = PathUtil.folderOf(file);
        // Ohne Optimierung, sonst springen die Schritte und Variablen fehlen
        run(List.of(compiler.toString(), "-g", "-O0", "-o", out.toString(), file.toString()), folder, "The program did not compile");
        Set<String> extensions = new java.util.HashSet<>(NATIVE);
        extensions.addAll(HEADERS);
        return lldb(cpp ? "C++" : "C", dap, out, folder, Set.copyOf(extensions), List.of());
    }

    // ---------------------------------------------------------------- Rust

    static DapLaunch rust(Path file) throws IOException {
        Path folder = PathUtil.folderOf(file);
        Path cargoToml = upward(folder, "Cargo.toml");
        Path program;
        Path cargo = ShellRegistry.findOnPath(exe("cargo")).orElse(null);
        Path rustc = ShellRegistry.findOnPath(exe("rustc")).orElse(null);
        if (cargoToml != null && cargo != null) {
            program = cargoBuild(cargo, cargoToml.getParent());
        } else if (rustc != null) {
            program = Files.createTempDirectory("gimbal-debug").resolve(stem(file) + (ShellRegistry.isWindows() ? ".exe" : ""));
            run(List.of(rustc.toString(), "-g", "-C", "opt-level=0", "-o", program.toString(), file.toString()), folder, "The program did not compile");
        } else {
            throw new DapLaunch.Missing("Debugging Rust needs Rust.", "winget install Rustlang.Rustup");
        }
        Path dap = lldbDap(rustc == null ? null : rustc.getParent())
                .orElseThrow(() -> new DapLaunch.Missing("Debugging Rust needs lldb-dap, which comes with LLVM.", LLVM_INSTALL));
        return lldb("Rust", dap, program, cargoToml != null ? cargoToml.getParent() : folder, DapLaunch.RUST, List.of(RUST_PANIC));
    }

    /** Baut mit cargo und liest aus den JSON-Meldungen, wo das Programm liegt. */
    private static Path cargoBuild(Path cargo, Path project) throws IOException {
        List<String> lines = run(List.of(cargo.toString(), "build", "--message-format=json-render-diagnostics"), project, "The program did not compile");
        Path found = null;
        for (String line : lines) {
            if (!line.startsWith("{")) continue;
            JsonNode n = Json.MAPPER.readTree(line);
            if (!"compiler-artifact".equals(n.path("reason").asText()) || !n.hasNonNull("executable")) continue;
            boolean bin = false;
            for (JsonNode k : n.path("target").path("kind")) bin |= "bin".equals(k.asText());
            if (bin) found = Path.of(n.get("executable").asText());
        }
        if (found == null) throw new IOException("cargo built no program to run in " + project + ". Debugging needs a binary crate.");
        return found;
    }

    private static DapLaunch lldb(String language, Path dap, Path program, Path folder, Set<String> extensions, List<String> stopAt) throws IOException {
        int port = DapLaunch.freePort();
        List<String> terminal = List.of(dap.toString(), "--connection", "listen://" + DapSession.HOST + ":" + port,
                "--connection-timeout", String.valueOf(LINGER_SECONDS));
        Map<String, Object> launch = new LinkedHashMap<>();
        launch.put("request", "launch");
        launch.put("name", "Gimbal");
        launch.put("program", program.toString());
        launch.put("cwd", folder.toString());
        launch.put("stopOnEntry", false);
        return new DapLaunch(language, "lldb-dap", List.of(), port, 30, launch, extensions, terminal, folder, stopAt);
    }

    /**
     * lldb-dap: im PATH, neben dem Compiler (llvm-mingw hat beides in bin), in der ueblichen LLVM-Installation
     * oder dort, wo winget llvm-mingw ablegt.
     */
    static Optional<Path> lldbDap(Path besideCompiler) {
        String exe = exe("lldb-dap");
        Optional<Path> found = ShellRegistry.findOnPath(exe);
        if (found.isPresent()) return found;
        List<Path> dirs = new ArrayList<>();
        if (besideCompiler != null) dirs.add(besideCompiler);
        for (String n : List.of("clang", "gcc", "rustc")) ShellRegistry.findOnPath(exe(n)).ifPresent(p -> dirs.add(p.getParent()));
        if (ShellRegistry.isWindows()) {
            String programs = System.getenv("ProgramFiles");
            if (programs != null) dirs.add(Path.of(programs, "LLVM", "bin"));
            String local = System.getenv("LOCALAPPDATA");
            if (local != null) dirs.addAll(wingetLlvmMingw(Path.of(local, "Microsoft", "WinGet", "Packages")));
        } else {
            dirs.add(Path.of("/usr/bin"));
        }
        return dirs.stream().map(d -> d.resolve(exe)).filter(Files::isRegularFile).findFirst();
    }

    private static List<Path> wingetLlvmMingw(Path packages) {
        List<Path> dirs = new ArrayList<>();
        try (DirectoryStream<Path> ps = Files.newDirectoryStream(packages, "MartinStorsjo.LLVM-MinGW*")) {
            for (Path p : ps) {
                try (DirectoryStream<Path> inner = Files.newDirectoryStream(p, "llvm-mingw*")) {
                    for (Path q : inner) dirs.add(q.resolve("bin"));
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // nicht installiert
        }
        return dirs;
    }

    // ---------------------------------------------------------------- C#

    static DapLaunch csharp(Path file) throws IOException {
        Path dotnet = dotnetSdk().orElseThrow(() -> new DapLaunch.Missing("Debugging C# needs the .NET SDK.", "winget install Microsoft.DotNet.SDK.10"));
        Path dbg = netcoredbg().orElseThrow(() -> new DapLaunch.Missing(
                "Debugging C# needs netcoredbg. Download it from github.com/Samsung/netcoredbg/releases and put it in your PATH.", ""));
        Path folder = PathUtil.folderOf(file);
        Path project = csproj(folder);
        // Ohne Projekt baut .NET 10 die eine Datei allein ("file-based app")
        Path target = project != null ? project : file;
        List<String> lines = run(List.of(dotnet.toString(), "build", target.toString(), "-c", "Debug", "-nologo", "-v", "minimal",
                "-p:GenerateFullPaths=true"), target.getParent(), "The program did not build");
        Path dll = builtDll(lines).orElseThrow(() -> new IOException("dotnet build did not say where the program is:\n" + tail(lines)));
        int port = DapLaunch.freePort();
        List<String> terminal = List.of(dbg.toString(), "--interpreter=vscode", "--server=" + port);
        Map<String, Object> launch = new LinkedHashMap<>();
        launch.put("request", "launch");
        launch.put("name", "Gimbal");
        launch.put("program", dll.toString());
        launch.put("cwd", folder.toString());
        launch.put("stopAtEntry", false);
        launch.put("justMyCode", true);
        launch.put("console", "internalConsole");
        return new DapLaunch("C#", "coreclr", List.of(), port, 30, launch, DapLaunch.CSHARP, terminal, folder, List.of());
    }

    /** Die Zeile "Name -> C:\...\Name.dll" aus der Ausgabe von dotnet build. */
    static Optional<Path> builtDll(List<String> lines) {
        Path found = null;
        for (String line : lines) {
            int arrow = line.lastIndexOf(" -> ");
            if (arrow < 0) continue;
            String path = line.substring(arrow + 4).strip();
            if (path.toLowerCase(Locale.ROOT).endsWith(".dll")) found = Path.of(path);
        }
        return Optional.ofNullable(found);
    }

    /** dotnet mit SDK; oft ist nur die Laufzeit installiert, dann fehlt der Ordner sdk und "dotnet build" scheitert wirr. */
    static Optional<Path> dotnetSdk() {
        List<Path> found = new ArrayList<>();
        ShellRegistry.findOnPath(exe("dotnet")).ifPresent(found::add);
        String root = System.getenv("DOTNET_ROOT");
        if (root != null && !root.isBlank()) found.add(Path.of(root, exe("dotnet")));
        return found.stream().filter(CompiledLaunch::hasSdk).findFirst();
    }

    static boolean hasSdk(Path dotnet) {
        Path sdk = dotnet.getParent() == null ? null : dotnet.getParent().resolve("sdk");
        if (sdk == null || !Files.isRegularFile(dotnet) || !Files.isDirectory(sdk)) return false;
        try (var s = Files.list(sdk)) {
            return s.anyMatch(Files::isDirectory);
        } catch (IOException e) {
            return false;
        }
    }

    /** netcoredbg: mitgeliefert oder im PATH. */
    static Optional<Path> netcoredbg() {
        String exe = exe("netcoredbg");
        return Bundle.resolve("debug", "netcoredbg", exe).or(() -> ShellRegistry.findOnPath(exe));
    }

    /** Das naechste Projekt ueber der Datei; mehrere in einem Ordner: das mit dem Namen des Ordners, sonst das erste. */
    static Path csproj(Path folder) {
        for (Path p = folder; p != null && !PathUtil.neverAProject(p); p = p.getParent()) {
            List<Path> found = new ArrayList<>();
            try (DirectoryStream<Path> ps = Files.newDirectoryStream(p, "*.csproj")) {
                ps.forEach(found::add);
            } catch (IOException e) {
                continue;
            }
            if (found.isEmpty()) continue;
            String name = Texts.name(p) + ".csproj";
            return found.stream().filter(f -> Texts.name(f).equalsIgnoreCase(name)).findFirst()
                    .orElse(found.stream().sorted().findFirst().orElseThrow());
        }
        return null;
    }

    // ---------------------------------------------------------------- Hilfen

    private static String exe(String name) {
        return ShellRegistry.isWindows() ? name + ".exe" : name;
    }

    private static String stem(Path file) {
        String name = Texts.name(file);
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name : name.substring(0, dot);
    }

    private static Path upward(Path folder, String name) {
        for (Path p = folder; p != null && !PathUtil.neverAProject(p); p = p.getParent()) {
            if (Files.isRegularFile(p.resolve(name))) return p.resolve(name);
        }
        return null;
    }

    /** Startet ein Werkzeug, wartet hoechstens fuenf Minuten und gibt seine Ausgabe zurueck; scheitert es, steht sie in der Meldung. */
    static List<String> run(List<String> command, Path dir, String failure) throws IOException {
        Process p = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        p.getOutputStream().close();
        List<String> lines = new ArrayList<>();
        // Die Ausgabe nebenher lesen, sonst bleibt ein Werkzeug mit voller Pipe stehen
        Thread reader = new Thread(() -> {
            try (var in = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                for (String l = in.readLine(); l != null; l = in.readLine()) synchronized (lines) { lines.add(l); }
            } catch (IOException ignored) {
                // Prozess beendet
            }
        }, "gimbal-build-output");
        reader.setDaemon(true);
        reader.start();
        try {
            if (!p.waitFor(5, TimeUnit.MINUTES)) {
                p.descendants().forEach(ProcessHandle::destroyForcibly);
                p.destroyForcibly();
                throw new IOException(failure + ": it took longer than five minutes.");
            }
            reader.join(5000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            p.destroyForcibly();
            throw new IOException(failure + ": interrupted.");
        }
        List<String> copy;
        synchronized (lines) { copy = List.copyOf(lines); }
        if (p.exitValue() != 0) throw new IOException(failure + ":\n" + tail(copy));
        return copy;
    }

    /** Die letzten Zeilen, dort steht bei Compilern meist der Fehler. */
    static String tail(List<String> lines) {
        List<String> shown = lines.stream().filter(l -> !l.isBlank()).toList();
        return String.join("\n", shown.subList(Math.max(0, shown.size() - 15), shown.size()));
    }
}
