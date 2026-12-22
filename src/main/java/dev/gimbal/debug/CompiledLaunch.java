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
    /** llvm-mingw bringt unter Windows clang und lldb-dap in einem Ordner mit. */
    static final String LLVM_INSTALL = "winget install MartinStorsjo.LLVM-MinGW.UCRT";
    static final String RUST_INSTALL_WINDOWS = "winget install Rustlang.Rustup";
    static final String RUST_INSTALL_UNIX = "curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh";
    /** So lange wartet lldb-dap nach dem Ende der Sitzung auf eine neue Verbindung, bevor es sich beendet. */
    static final int LINGER_SECONDS = 10;

    private CompiledLaunch() {
    }

    // ---------------------------------------------------------------- C und C++

    static DapLaunch nativeCode(Path file) throws IOException {
        boolean cpp = !"c".equals(DapLaunch.extension(file));
        List<String> names = cpp ? List.of("clang++", "g++") : List.of("clang", "gcc");
        Path compiler = names.stream().map(CompiledLaunch::exe).map(ShellRegistry::findOnPath).flatMap(Optional::stream).findFirst()
                .orElseThrow(() -> needLlvm("Debugging " + (cpp ? "C++" : "C") + " needs clang or gcc"));
        Path dap = lldbDap(compiler.getParent())
                .orElseThrow(() -> needLlvm("Debugging " + (cpp ? "C++" : "C") + " needs lldb-dap, which comes with LLVM"));
        Set<String> extensions = new java.util.HashSet<>(NATIVE);
        extensions.addAll(HEADERS);
        // Ein ganzes Projekt, wenn es eins gibt: Sonst fehlten die anderen Dateien und Bibliotheken
        Path cmake = topmost(PathUtil.folderOf(file), "CMakeLists.txt");
        if (cmake != null) {
            Path program = cmakeBuild(cmake.getParent(), file, compiler);
            return lldb(cpp ? "C++" : "C", dap, program, cmake.getParent(), Set.copyOf(extensions), List.of());
        }
        Path make = upward(PathUtil.folderOf(file), "Makefile");
        if (make == null) make = upward(PathUtil.folderOf(file), "makefile");
        if (make != null) {
            Path program = makeBuild(make.getParent());
            return lldb(cpp ? "C++" : "C", dap, program, make.getParent(), Set.copyOf(extensions), List.of());
        }
        Path out = Files.createTempDirectory("gimbal-debug").resolve(stem(file) + (ShellRegistry.isWindows() ? ".exe" : ""));
        Path folder = PathUtil.folderOf(file);
        // Ohne Optimierung, sonst springen die Schritte und Variablen fehlen
        run(List.of(compiler.toString(), "-g", "-O0", "-o", out.toString(), file.toString()), folder, "The program did not compile");
        return lldb(cpp ? "C++" : "C", dap, out, folder, Set.copyOf(extensions), List.of());
    }

    /** Eigener Ordner fuer den Debug-Build, damit ein Release-Build daneben unberuehrt bleibt. */
    static final String CMAKE_BUILD = "build-gimbal-debug";

    /**
     * Baut ein CMake-Projekt mit Debug-Informationen. Welches Programm zur Datei gehoert, sagt die File-API von CMake: das
     * Ziel, unter dessen Quellen sie steht; sonst das einzige Programm des Projekts.
     */
    static Path cmakeBuild(Path project, Path file, Path compiler) throws IOException {
        Path tool = ShellRegistry.findOnPath(exe("cmake")).orElseThrow(() -> new DapLaunch.Missing(
                "This is a CMake project, and building it needs CMake. Install it from cmake.org or with your package manager.", ""));
        Path build = project.resolve(CMAKE_BUILD);
        Files.createDirectories(build.resolve(".cmake/api/v1/query"));
        Files.writeString(build.resolve(".cmake/api/v1/query/codemodel-v2"), "");
        run(cmakeConfigure(tool, project, build, compiler), project, "CMake could not set up the project");
        run(List.of(tool.toString(), "--build", build.toString(), "--config", "Debug"), project, "The program did not compile");
        return cmakeProgram(build, file).orElseThrow(() -> new IOException("The CMake project builds no program to debug for " + file.getFileName() + "."));
    }

    /**
     * Befehl zum Einrichten. Mit demselben Compiler wie bei einzelnen Dateien, denn dessen Debug-Informationen versteht
     * lldb; unter Windows naehme CMake sonst Visual Studio und MSVC, wenn es installiert ist, und ohne einen Generator,
     * der zu clang passt (Ninja oder MinGW-Make), scheiterte es ganz. Steht der Build-Ordner schon, bleibt er, wie er ist.
     */
    static List<String> cmakeConfigure(Path tool, Path project, Path build, Path compiler) {
        List<String> c = new ArrayList<>(List.of(tool.toString(), "-S", project.toString(), "-B", build.toString(), "-DCMAKE_BUILD_TYPE=Debug"));
        if (compiler == null || Files.exists(build.resolve("CMakeCache.txt"))) return c;
        if (ShellRegistry.isWindows()) {
            Optional<Path> ninja = ShellRegistry.findOnPath(exe("ninja"));
            Optional<Path> make = ShellRegistry.findOnPath(exe("mingw32-make")).or(() -> ShellRegistry.findOnPath(exe("make")));
            if (ninja.isPresent()) c.addAll(List.of("-G", "Ninja", "-DCMAKE_MAKE_PROGRAM=" + ninja.get()));
            else if (make.isPresent()) c.addAll(List.of("-G", "MinGW Makefiles", "-DCMAKE_MAKE_PROGRAM=" + make.get()));
        }
        String name = compiler.getFileName().toString();
        boolean gnu = name.startsWith("g");
        Path dir = compiler.getParent();
        Path cc = dir == null ? compiler : dir.resolve(exe(gnu ? "gcc" : "clang"));
        Path cxx = dir == null ? compiler : dir.resolve(exe(gnu ? "g++" : "clang++"));
        c.add("-DCMAKE_C_COMPILER=" + (Files.isRegularFile(cc) ? cc : compiler));
        c.add("-DCMAKE_CXX_COMPILER=" + (Files.isRegularFile(cxx) ? cxx : compiler));
        return c;
    }

    /** Liest die Antwort der CMake-File-API: Programme samt ihren Quellen. */
    static Optional<Path> cmakeProgram(Path build, Path file) throws IOException {
        Path reply = build.resolve(".cmake/api/v1/reply");
        Path index = newestFirst(reply, "index-*.json").stream().findFirst().orElse(null);
        if (index == null) return Optional.empty();
        JsonNode root = Json.MAPPER.readTree(index.toFile());
        String codemodel = null;
        for (JsonNode o : root.path("objects")) if ("codemodel".equals(o.path("kind").asText())) codemodel = o.path("jsonFile").asText();
        if (codemodel == null) return Optional.empty();
        JsonNode model = Json.MAPPER.readTree(reply.resolve(codemodel).toFile());
        Path source = Path.of(model.path("paths").path("source").asText(build.toString()));
        List<Path> programs = new ArrayList<>();
        Path own = null;
        for (JsonNode t : model.path("configurations").path(0).path("targets")) {
            JsonNode target = Json.MAPPER.readTree(reply.resolve(t.path("jsonFile").asText()).toFile());
            if (!"EXECUTABLE".equals(target.path("type").asText()) || target.path("artifacts").isEmpty()) continue;
            Path program = build.resolve(target.path("artifacts").path(0).path("path").asText()).normalize();
            programs.add(program);
            for (JsonNode s : target.path("sources")) {
                Path p = source.resolve(s.path("path").asText()).normalize();
                if (sameFile(p, file)) own = program;
            }
        }
        if (own != null) return Optional.of(own);
        return programs.size() == 1 ? Optional.of(programs.get(0)) : Optional.empty();
    }

    private static boolean sameFile(Path a, Path b) {
        try {
            return Files.exists(a) && Files.exists(b) ? Files.isSameFile(a, b) : a.equals(b);
        } catch (IOException e) {
            return a.equals(b);
        }
    }

    /** Baut mit make und Debug-Schaltern; das Programm ist die ausfuehrbare Datei, die dabei neu entstanden ist. */
    static Path makeBuild(Path project) throws IOException {
        Path tool = List.of("make", "mingw32-make", "gmake").stream().map(CompiledLaunch::exe).map(ShellRegistry::findOnPath)
                .flatMap(Optional::stream).findFirst().orElseThrow(() -> new DapLaunch.Missing(
                        "This project has a Makefile, and building it needs make. Install it with your package manager.", ""));
        long before = System.currentTimeMillis() - 1000;
        run(List.of(tool.toString(), "CFLAGS=-g -O0", "CXXFLAGS=-g -O0"), project, "The program did not compile");
        return newProgram(project, before).orElseThrow(() -> new IOException(
                "make finished, but no new program appeared in " + project + ". Debugging needs a program the Makefile builds."));
    }

    /** Die zuletzt geaenderte ausfuehrbare Datei im Ordner oder eine Ebene tiefer, juenger als since. */
    static Optional<Path> newProgram(Path project, long since) throws IOException {
        try (var files = Files.walk(project, 2)) {
            return files.filter(Files::isRegularFile).filter(CompiledLaunch::isProgram).filter(p -> modified(p) >= since)
                    .max(java.util.Comparator.comparingLong(CompiledLaunch::modified));
        }
    }

    private static boolean isProgram(Path p) {
        String name = p.getFileName().toString();
        if (ShellRegistry.isWindows()) return name.endsWith(".exe");
        return Files.isExecutable(p) && !name.contains(".");
    }

    private static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    /** Die oberste Datei dieses Namens ueber folder, bei CMake die Wurzel des Projekts. */
    static Path topmost(Path folder, String name) {
        Path found = null;
        for (Path p = folder; p != null && !PathUtil.neverAProject(p); p = p.getParent()) {
            if (Files.isRegularFile(p.resolve(name))) found = p.resolve(name);
        }
        return found;
    }

    // ---------------------------------------------------------------- Rust

    static DapLaunch rust(Path file) throws IOException {
        Path folder = PathUtil.folderOf(file);
        Path cargoToml = upward(folder, "Cargo.toml");
        Path program;
        Path cargo = ShellRegistry.findOnPath(exe("cargo")).orElse(null);
        Path rustc = ShellRegistry.findOnPath(exe("rustc")).orElse(null);
        if (cargoToml != null && cargo != null) {
            // Wie unten bei rustc: unter Windows-GNU der eigene Linker von Rust, sonst fehlt libgcc (TOML mit einfachen
            // Anfuehrungszeichen: doppelte gingen unter Windows beim Start von cargo verloren)
            boolean gnu = rustc != null && host(rustc, folder).endsWith("windows-gnu");
            program = cargoBuild(cargo, cargoToml.getParent(), gnu ? List.of("--config", "target." + host(rustc, folder)
                    + ".rustflags=['-C', 'link-self-contained=yes']") : List.of());
        } else if (rustc != null) {
            program = Files.createTempDirectory("gimbal-debug").resolve(stem(file) + (ShellRegistry.isWindows() ? ".exe" : ""));
            List<String> command = new ArrayList<>(List.of(rustc.toString(), "-g", "-C", "opt-level=0"));
            // Windows-GNU nimmt sonst den ersten mingw-gcc im PATH; der aus llvm-mingw hat kein libgcc, der eigene Linker von Rust schon
            if (host(rustc, folder).endsWith("windows-gnu")) command.addAll(List.of("-C", "link-self-contained=yes"));
            command.addAll(List.of("-o", program.toString(), file.toString()));
            run(command, folder, "The program did not compile");
        } else {
            throw new DapLaunch.Missing("Debugging Rust needs Rust.", ShellRegistry.isWindows() ? RUST_INSTALL_WINDOWS : RUST_INSTALL_UNIX);
        }
        Path dap = lldbDap(rustc == null ? null : rustc.getParent())
                .orElseThrow(() -> needLlvm("Debugging Rust needs lldb-dap, which comes with LLVM"));
        DapLaunch launch = lldb("Rust", dap, program, cargoToml != null ? cargoToml.getParent() : folder, DapLaunch.RUST, List.of(RUST_PANIC));
        // Ohne die Darstellungen von Rust zeigt lldb bei Vec und String nur das Innenleben (buf, len)
        if (rustc != null) formatters(rustc, folder).ifPresent(py -> launch.attach().put("initCommands", List.of("command script import \"" + py.toString().replace('\\', '/') + "\"")));
        return launch;
    }

    /** lldb_lookup.py aus der Installation von Rust; braucht ein lldb mit Python, wie das aus llvm-mingw. */
    static Optional<Path> formatters(Path rustc, Path folder) {
        try {
            List<String> lines = run(List.of(rustc.toString(), "--print", "sysroot"), folder, "rustc did not start");
            if (lines.isEmpty()) return Optional.empty();
            Path py = Path.of(lines.get(0).strip(), "lib", "rustlib", "etc", "lldb_lookup.py");
            return Files.isRegularFile(py) ? Optional.of(py) : Optional.empty();
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Die Plattform, fuer die rustc baut, etwa "x86_64-pc-windows-gnu"; leer, wenn rustc es nicht sagt. */
    static String host(Path rustc, Path folder) throws IOException {
        return host(run(List.of(rustc.toString(), "-vV"), folder, "rustc did not start"));
    }

    static String host(List<String> versionLines) {
        return versionLines.stream().filter(l -> l.startsWith("host:")).map(l -> l.substring(5).strip()).findFirst().orElse("");
    }

    /** Baut mit cargo und liest aus den JSON-Meldungen, wo das Programm liegt. */
    static Path cargoBuild(Path cargo, Path project) throws IOException {
        return cargoBuild(cargo, project, List.of());
    }

    /** @param extra weitere Schalter fuer "cargo build" */
    static Path cargoBuild(Path cargo, Path project, List<String> extra) throws IOException {
        List<String> command = new ArrayList<>(List.of(cargo.toString(), "build", "--message-format=json-render-diagnostics"));
        command.addAll(extra);
        List<String> lines = run(command, project, "The program did not compile");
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
            // Mac: Xcode bzw. die Command Line Tools, Homebrew (Apple Silicon und Intel)
            dirs.addAll(List.of(Path.of("/Library/Developer/CommandLineTools/usr/bin"),
                    Path.of("/Applications/Xcode.app/Contents/Developer/usr/bin"),
                    Path.of("/opt/homebrew/opt/llvm/bin"), Path.of("/usr/local/opt/llvm/bin"),
                    Path.of("/usr/bin"), Path.of("/usr/local/bin")));
            // Debian und Ubuntu: /usr/lib/llvm-18/bin, die neueste zuerst
            dirs.addAll(newestFirst(Path.of("/usr/lib"), "llvm-*").stream().map(d -> d.resolve("bin")).toList());
        }
        Optional<Path> plain = dirs.stream().map(d -> d.resolve(exe)).filter(Files::isRegularFile).findFirst();
        if (plain.isPresent() || ShellRegistry.isWindows()) return plain;
        // Debian und Ubuntu legen es auch als lldb-dap-18 in /usr/bin ab
        return newestFirst(Path.of("/usr/bin"), "lldb-dap-*").stream().filter(Files::isRegularFile).findFirst();
    }

    /** Eintraege eines Ordners nach Muster, die mit der hoechsten Versionsnummer zuerst. */
    static List<Path> newestFirst(Path dir, String glob) {
        List<Path> found = new ArrayList<>();
        try (DirectoryStream<Path> ps = Files.newDirectoryStream(dir, glob)) {
            ps.forEach(found::add);
        } catch (IOException | RuntimeException ignored) {
            // gibt es hier nicht
        }
        found.sort(java.util.Comparator.comparingInt((Path p) -> version(Texts.name(p))).reversed());
        return found;
    }

    private static int version(String name) {
        String digits = name.replaceAll("^\\D*(\\d+).*$", "$1");
        try {
            return digits.equals(name) ? -1 : Integer.parseInt(digits);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** Was fehlt und wie man es je System bekommt; unter Linux kennt Gimbal den Paketmanager nicht und sagt nur, was fehlt. */
    static DapLaunch.Missing needLlvm(String what) {
        if (ShellRegistry.isWindows()) return new DapLaunch.Missing(what + ".", LLVM_INSTALL);
        if (isMac()) return new DapLaunch.Missing(what + ". The Xcode Command Line Tools have both.", "xcode-select --install");
        return new DapLaunch.Missing(what + ". Install clang and lldb with your package manager, e.g. sudo apt install clang lldb.", "");
    }

    static DapLaunch.Missing needDotnet() {
        String what = "Debugging C# needs the .NET SDK.";
        if (ShellRegistry.isWindows()) return new DapLaunch.Missing(what, "winget install Microsoft.DotNet.SDK.10");
        if (isMac()) return new DapLaunch.Missing(what, "brew install --cask dotnet-sdk");
        return new DapLaunch.Missing(what + " See learn.microsoft.com/dotnet/core/install/linux.", "");
    }

    static boolean isMac() {
        return System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("mac");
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
        Path dotnet = dotnetSdk().orElseThrow(CompiledLaunch::needDotnet);
        Path dbg = netcoredbg().orElseThrow(() -> new DapLaunch.Missing(
                "Debugging C# needs netcoredbg. Download it from github.com/Samsung/netcoredbg/releases and put it in your PATH.", ""));
        Path folder = PathUtil.folderOf(file);
        Path project = csproj(folder);
        // Ohne Projekt baut .NET 10 die eine Datei allein ("file-based app")
        Path target = project != null ? project : file;
        List<String> lines = run(List.of(dotnet.toString(), "build", target.toString(), "-c", "Debug", "-nologo", "-v", "minimal",
                "-p:GenerateFullPaths=true",
                // Eine Datei ohne Projekt baut .NET wie fuer AOT, und damit ohne Startup-Hooks; den braucht das Debuggen
                "-p:StartupHookSupport=true"), target.getParent(), "The program did not build");
        Path dll = builtDll(lines).orElseThrow(() -> new IOException("dotnet build did not say where the program is:\n" + tail(lines)));
        int port = DapLaunch.freePort();
        // netcoredbg stuerzt unter Windows im Server-Modus ab (3.1 und 3.2); ueber stdin/stdout laeuft es, die Bruecke
        // im Terminal haengt es an einen Port. Das Programm startet die Bruecke selbst, angehalten, mit dem Terminal als
        // Konsole: So gehen Eingaben wie Console.ReadLine, obwohl stdin des Adapters fuer die Nachrichten gebraucht wird.
        Path hook = debugHook(dotnet, tfmOf(dll), dev.gimbal.core.AppDirs.standard().root().resolve("dotnet-hook"));
        List<String> terminal = relay(port, List.of(hook.toString(), dotnet.toString(), dll.toString()), List.of(dbg.toString(), "--interpreter=vscode"));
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

    /** Befehlszeile fuer {@link DapRelay}: dasselbe Java wie Gimbal, Klassenpfad nur mit dem Noetigsten, damit er kurz bleibt. */
    static List<String> relay(int port, List<String> adapter) {
        return relay(port, List.of(), adapter);
    }

    /** @param program leer = der Adapter startet es; sonst Startup-Hook und Programm, das die Bruecke im Terminal startet */
    static List<String> relay(int port, List<String> program, List<String> adapter) {
        Path runtime = Path.of(System.getProperty("java.home"), "bin", exe("java"));
        java.util.LinkedHashSet<String> path = new java.util.LinkedHashSet<>();
        for (Class<?> c : new Class<?>[]{DapRelay.class, com.fasterxml.jackson.databind.ObjectMapper.class,
                com.fasterxml.jackson.core.JsonFactory.class, com.fasterxml.jackson.annotation.JsonAutoDetect.class}) {
            path.add(location(c));
        }
        List<String> c = new ArrayList<>(List.of(runtime.toString(), "-cp", String.join(java.io.File.pathSeparator, path),
                DapRelay.class.getName(), String.valueOf(port)));
        if (!program.isEmpty()) {
            c.add("--start");
            c.addAll(program);
            c.add("--");
        }
        c.addAll(adapter);
        return c;
    }

    private static String location(Class<?> c) {
        try {
            return Path.of(c.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        } catch (java.net.URISyntaxException | RuntimeException e) {
            return System.getProperty("java.class.path");
        }
    }

    /** Quelltext des Startup-Hooks: haelt das Programm vor Main fest, bis die Datei aus {@link DapRelay#GO} erscheint. */
    static final String HOOK_SOURCE = """
            internal class StartupHook {
                public static void Initialize() {
                    string go = System.Environment.GetEnvironmentVariable("GIMBAL_DEBUG_GO");
                    if (string.IsNullOrEmpty(go)) return;
                    System.DateTime end = System.DateTime.UtcNow.AddSeconds(60);
                    while (!System.IO.File.Exists(go) && System.DateTime.UtcNow < end) System.Threading.Thread.Sleep(10);
                }
            }
            """;

    /**
     * Der Startup-Hook fuer dieses Zielframework, einmal gebaut und dann wiederverwendet. Er braucht kein Paket aus dem
     * Netz: Das Zielframework des Programms ist schon da, sonst haette es sich nicht bauen lassen.
     */
    static Path debugHook(Path dotnet, String tfm, Path cache) throws IOException {
        Path folder = cache.resolve("v1-" + tfm.replaceAll("[^A-Za-z0-9.]", "_"));
        Path dll = folder.resolve("out").resolve("GimbalDebugHook.dll");
        if (Files.isRegularFile(dll)) return dll;
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("GimbalDebugHook.csproj"), """
                <Project Sdk="Microsoft.NET.Sdk">
                  <PropertyGroup>
                    <TargetFramework>%s</TargetFramework>
                    <ImplicitUsings>disable</ImplicitUsings>
                    <Nullable>disable</Nullable>
                    <DebugType>none</DebugType>
                  </PropertyGroup>
                </Project>
                """.formatted(tfm));
        Files.writeString(folder.resolve("StartupHook.cs"), HOOK_SOURCE);
        run(List.of(dotnet.toString(), "build", folder.resolve("GimbalDebugHook.csproj").toString(), "-c", "Release", "-nologo", "-v", "minimal",
                "-o", folder.resolve("out").toString()), folder, "The helper for debugging C# did not build");
        if (!Files.isRegularFile(dll)) throw new IOException("The helper for debugging C# did not build: " + dll + " is missing");
        return dll;
    }

    /** Zielframework aus der runtimeconfig.json neben der DLL, etwa "net10.0"; ohne sie das Framework, mit dem gebaut wurde. */
    static String tfmOf(Path dll) {
        String name = dll.getFileName().toString();
        Path config = dll.resolveSibling(name.substring(0, name.length() - 4) + ".runtimeconfig.json");
        try {
            String tfm = Json.MAPPER.readTree(config.toFile()).path("runtimeOptions").path("tfm").asText("");
            if (!tfm.isBlank()) return tfm;
        } catch (IOException | RuntimeException e) {
            // dann der Ordnername
        }
        Path parent = dll.getParent();
        String folder = parent == null ? "" : parent.getFileName().toString();
        return folder.matches("net\\d+\\.\\d+") ? folder : "net8.0";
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
