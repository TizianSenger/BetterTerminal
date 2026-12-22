package dev.gimbal.debug;

import dev.gimbal.core.PathUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** Was sich ohne Compiler und Adapter pruefen laesst; das Debuggen selbst prueft DapSessionTest. */
class CompiledLaunchTest {
    private Path dir;

    @BeforeEach
    void folder() throws IOException {
        dir = Files.createDirectories(Path.of("target", "compiled-test", java.util.UUID.randomUUID().toString())).toAbsolutePath();
    }

    @AfterEach
    void cleanUp() {
        PathUtil.deleteTree(dir);
    }

    @Test
    void readsWhereDotnetBuildPutTheProgram() {
        List<String> lines = List.of(
                "  Determining projects to restore...",
                "  Shared -> C:\\work\\Shared\\bin\\Debug\\net10.0\\Shared.dll",
                "  Probe -> C:\\work\\Probe\\bin\\Debug\\net10.0\\Probe.dll",
                "  Probe -> C:\\work\\Probe\\bin\\Debug\\net10.0\\Probe.xml",
                "Build succeeded.");
        // Das zuletzt gebaute Projekt ist das gewuenschte, die anderen sind seine Abhaengigkeiten
        assertEquals(Path.of("C:\\work\\Probe\\bin\\Debug\\net10.0\\Probe.dll"), CompiledLaunch.builtDll(lines).orElseThrow());
        assertTrue(CompiledLaunch.builtDll(List.of("Build succeeded.")).isEmpty());
    }

    @Test
    void findsTheProjectAboveTheFile() throws IOException {
        Path app = Files.createDirectories(dir.resolve("App").resolve("src"));
        assertNull(CompiledLaunch.csproj(app), "ohne Projekt baut .NET die Datei allein");
        Files.writeString(dir.resolve("App").resolve("Tests.csproj"), "<Project/>");
        Files.writeString(dir.resolve("App").resolve("App.csproj"), "<Project/>");
        assertEquals(dir.resolve("App").resolve("App.csproj"), CompiledLaunch.csproj(app), "das mit dem Namen des Ordners");
        Files.delete(dir.resolve("App").resolve("App.csproj"));
        assertEquals(dir.resolve("App").resolve("Tests.csproj"), CompiledLaunch.csproj(app));
    }

    @Test
    void failingToolShowsItsLastLines() throws IOException {
        // Ein Java-Werkzeug, das es ueberall gibt: java selbst mit einer Klasse, die fehlt
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        IOException e = assertThrows(IOException.class, () -> CompiledLaunch.run(List.of(java.toString(), "GibtEsNicht"), dir, "The program did not compile"));
        assertTrue(e.getMessage().startsWith("The program did not compile:\n"), e.getMessage());
        assertTrue(e.getMessage().contains("GibtEsNicht"), e.getMessage());
        assertEquals(List.of(), CompiledLaunch.run(List.of(java.toString(), "-version"), dir, "x").stream().filter(String::isBlank).toList());
    }

    @Test
    void tailKeepsTheLastFifteenLines() {
        List<String> lines = IntStream.rangeClosed(1, 40).mapToObj(i -> i % 2 == 0 ? "" : "Zeile " + i).toList();
        String tail = CompiledLaunch.tail(lines);
        assertEquals(15, tail.lines().count());
        assertTrue(tail.startsWith("Zeile 11\n") && tail.endsWith("Zeile 39"), tail);
    }

    @Test
    void lldbDapBesideTheCompiler() throws IOException {
        Path bin = Files.createDirectories(dir.resolve("llvm").resolve("bin"));
        String exe = System.getProperty("os.name").startsWith("Windows") ? "lldb-dap.exe" : "lldb-dap";
        Files.writeString(bin.resolve(exe), "");
        // Ein lldb-dap im PATH haette Vorrang; dann gibt es nichts zu pruefen
        if (dev.gimbal.terminal.ShellRegistry.findOnPath(exe).isPresent()) return;
        assertEquals(bin.resolve(exe), CompiledLaunch.lldbDap(bin).orElseThrow());
    }

    @Test
    void onlyTheRuntimeIsNoSdk() throws IOException {
        Path dotnet = dir.resolve("dotnet").resolve(System.getProperty("os.name").startsWith("Windows") ? "dotnet.exe" : "dotnet");
        Files.createDirectories(dotnet.getParent().resolve("shared").resolve("Microsoft.NETCore.App").resolve("10.0.0"));
        Files.writeString(dotnet, "");
        assertFalse(CompiledLaunch.hasSdk(dotnet), "nur die Laufzeit");
        Files.createDirectories(dotnet.getParent().resolve("sdk"));
        assertFalse(CompiledLaunch.hasSdk(dotnet), "leerer Ordner sdk");
        Files.createDirectories(dotnet.getParent().resolve("sdk").resolve("10.0.100"));
        assertTrue(CompiledLaunch.hasSdk(dotnet));
    }

    @Test
    void readsTheRustHost() {
        assertEquals("x86_64-pc-windows-gnu", CompiledLaunch.host(List.of("rustc 1.100.1 (20ddd0171 2026-11-25)", "binary: rustc", "host: x86_64-pc-windows-gnu", "release: 1.100.1")));
        assertEquals("", CompiledLaunch.host(List.of("rustc 1.0")));
    }

    @Test
    void newestLlvmFirst() throws IOException {
        for (String n : List.of("llvm-9", "llvm-18", "llvm-14", "lldb-dap-17")) Files.createDirectories(dir.resolve(n));
        assertEquals(List.of("llvm-18", "llvm-14", "llvm-9"), CompiledLaunch.newestFirst(dir, "llvm-*").stream().map(p -> p.getFileName().toString()).toList());
        assertEquals(List.of(), CompiledLaunch.newestFirst(dir.resolve("fehlt"), "llvm-*"));
    }

    @Test
    void installHintsFitTheSystem() {
        DapLaunch.Missing llvm = CompiledLaunch.needLlvm("Debugging C needs clang or gcc");
        DapLaunch.Missing dotnet = CompiledLaunch.needDotnet();
        if (System.getProperty("os.name").startsWith("Windows")) {
            assertTrue(llvm.install.startsWith("winget "), llvm.install);
            assertTrue(dotnet.install.startsWith("winget "), dotnet.install);
        } else {
            assertFalse(llvm.install.contains("winget") || dotnet.install.contains("winget"), "kein winget ausserhalb von Windows");
        }
        assertTrue(llvm.getMessage().startsWith("Debugging C needs clang or gcc."), llvm.getMessage());
    }

    @Test
    void everyCompiledLanguageIsDebuggable() {
        for (String name : List.of("a.c", "a.cpp", "a.cc", "a.cxx", "a.rs", "a.cs")) assertTrue(DapLaunch.debuggable(Path.of(name)), name);
        assertFalse(DapLaunch.debuggable(Path.of("a.h")), "eine Kopfdatei allein laesst sich nicht starten");
        for (String id : List.of("c", "rust", "csharp")) assertTrue(DapLaunch.supports(id), id);
    }
    private static boolean onPath(String tool) {
        return dev.gimbal.terminal.ShellRegistry.findOnPath(tool + (dev.gimbal.terminal.ShellRegistry.isWindows() ? ".exe" : "")).isPresent();
    }

    /** Ein Makefile baut das ganze Projekt mit Debug-Schaltern; gestartet wird das Programm, das dabei neu entstand. */
    @Test
    void buildsAMakeProject() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue((onPath("make") || onPath("mingw32-make")) && onPath("clang"), "make und clang fehlen");
        Files.writeString(dir.resolve("haupt.c"), "#include <stdio.h>\nint zwei(void);\nint main(void) { printf(\"%d\\n\", zwei()); return 0; }\n");
        Files.writeString(dir.resolve("zwei.c"), "int zwei(void) { return 2; }\n");
        String exe = dev.gimbal.terminal.ShellRegistry.isWindows() ? "rechner.exe" : "rechner";
        Files.writeString(dir.resolve("Makefile"), exe + ": haupt.c zwei.c\n\tclang $(CFLAGS) -o " + exe + " haupt.c zwei.c\n");
        DapLaunch launch = DapLaunch.forFile(dir.resolve("haupt.c"));
        assertEquals(dir.resolve(exe).toString(), launch.attach().get("program"));
        assertEquals(dir, launch.directory());
        // Nichts Neues gebaut: das sagt Gimbal, statt ein altes Programm zu starten
        Thread.sleep(1500); // juenger als eine Sekunde zaehlt noch als neu
        Files.writeString(dir.resolve("Makefile"), "all:\n\t@echo nichts\n");
        assertThrows(IOException.class, () -> CompiledLaunch.makeBuild(dir));
    }

    /** Ein Cargo-Projekt baut cargo; das Programm nennt es selbst. */
    @Test
    void buildsACargoProject() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(onPath("cargo") && onPath("clang"), "cargo fehlt");
        Files.createDirectories(dir.resolve("src"));
        Files.writeString(dir.resolve("Cargo.toml"), "[package]\nname = \"probe\"\nversion = \"0.1.0\"\nedition = \"2021\"\n");
        Files.writeString(dir.resolve("src/main.rs"), "fn main() { println!(\"{}\", 1 + 1); }\n");
        try {
            DapLaunch launch = DapLaunch.forFile(dir.resolve("src/main.rs"));
            assertTrue(String.valueOf(launch.attach().get("program")).contains("probe"), launch.attach().toString());
        } catch (DapLaunch.Missing e) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, e.getMessage());
        }
        // Eine Bibliothek ohne Programm laesst sich nicht debuggen
        Files.delete(dir.resolve("src/main.rs"));
        Files.writeString(dir.resolve("src/lib.rs"), "pub fn eins() -> i32 { 1 }\n");
        Path cargo = dev.gimbal.terminal.ShellRegistry.findOnPath("cargo" + (dev.gimbal.terminal.ShellRegistry.isWindows() ? ".exe" : "")).orElseThrow();
        IOException e = assertThrows(IOException.class, () -> CompiledLaunch.cargoBuild(cargo, dir, List.of("--config", "target.x86_64-pc-windows-gnu.rustflags=['-C', 'link-self-contained=yes']")));
        assertTrue(e.getMessage().contains("binary crate"), e.getMessage());
    }

    /** Ohne CMake sagt Gimbal, was fehlt. */
    @Test
    void cmakeProjectWithoutCmake() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(onPath("cmake"), "CMake ist da");
        org.junit.jupiter.api.Assumptions.assumeTrue(onPath("clang"), "clang fehlt");
        Files.writeString(dir.resolve("CMakeLists.txt"), "project(p C)\nadd_executable(p main.c)\n");
        Files.writeString(dir.resolve("main.c"), "int main(void) { return 0; }\n");
        assertThrows(DapLaunch.Missing.class, () -> DapLaunch.forFile(dir.resolve("main.c")));
    }
    /** CMake bekommt den Compiler, dessen Debug-Informationen lldb versteht, und unter Windows einen passenden Generator. */
    @Test
    void cmakeUsesTheDebuggersToolchain() throws Exception {
        Path tools = Files.createDirectories(dir.resolve("llvm/bin"));
        String exe = dev.gimbal.terminal.ShellRegistry.isWindows() ? ".exe" : "";
        Path clang = Files.writeString(tools.resolve("clang" + exe), "");
        Files.writeString(tools.resolve("clang++" + exe), "");
        Path build = dir.resolve("build");
        List<String> c = CompiledLaunch.cmakeConfigure(Path.of("cmake"), dir, build, clang);
        assertTrue(c.contains("-DCMAKE_C_COMPILER=" + clang), c.toString());
        assertTrue(c.contains("-DCMAKE_CXX_COMPILER=" + tools.resolve("clang++" + exe)), c.toString());
        // gcc daneben: g++ fuer C++; fehlt es, derselbe
        Path gcc = Files.writeString(tools.resolve("gcc" + exe), "");
        assertTrue(CompiledLaunch.cmakeConfigure(Path.of("cmake"), dir, build, gcc).contains("-DCMAKE_CXX_COMPILER=" + gcc));
        // Ein schon eingerichteter Ordner bleibt, wie er ist
        Files.createDirectories(build);
        Files.writeString(build.resolve("CMakeCache.txt"), "");
        assertEquals(6, CompiledLaunch.cmakeConfigure(Path.of("cmake"), dir, build, clang).size());
        assertEquals(6, CompiledLaunch.cmakeConfigure(Path.of("cmake"), dir, dir.resolve("neu"), null).size());
    }

    /** Ein echtes CMake-Projekt, gebaut wie zum Debuggen; das Programm laeuft und gibt das Richtige aus. */
    @Test
    void buildsACMakeProject() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(onPath("cmake") && onPath("clang"), "CMake oder clang fehlt");
        Files.createDirectories(dir.resolve("src"));
        Files.writeString(dir.resolve("CMakeLists.txt"), "cmake_minimum_required(VERSION 3.16)\nproject(probe C)\nadd_executable(probe src/main.c src/zwei.c)\n");
        Files.writeString(dir.resolve("src/main.c"), "#include <stdio.h>\nint zwei(void);\nint main(void) { printf(\"%d\\n\", zwei() + 40); return 0; }\n");
        Files.writeString(dir.resolve("src/zwei.c"), "int zwei(void) { return 2; }\n");
        DapLaunch launch = DapLaunch.forFile(dir.resolve("src/zwei.c"));
        Path program = Path.of(String.valueOf(launch.attach().get("program")));
        assertTrue(Files.isRegularFile(program), program.toString());
        Process p = new ProcessBuilder(program.toString()).redirectErrorStream(true).start();
        assertEquals("42", new String(p.getInputStream().readAllBytes()).strip());
        String cache = Files.readString(dir.resolve(CompiledLaunch.CMAKE_BUILD).resolve("CMakeCache.txt"));
        assertTrue(cache.contains("CMAKE_C_COMPILER:") && cache.toLowerCase(java.util.Locale.ROOT).contains("clang"), "mit clang gebaut");
        // Zweimal: der Ordner bleibt und baut nur neu
        assertEquals(program, Path.of(String.valueOf(DapLaunch.forFile(dir.resolve("src/main.c")).attach().get("program"))));
    }
}
