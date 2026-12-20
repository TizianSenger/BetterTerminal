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
}
