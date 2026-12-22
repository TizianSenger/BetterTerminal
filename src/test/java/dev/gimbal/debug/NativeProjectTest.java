package dev.gimbal.debug;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.junit.jupiter.api.Assertions.*;

/** C und C++ als ganzes Projekt: welches Programm CMake fuer eine Datei baut, und was make neu erzeugt hat. */
class NativeProjectTest {
    @TempDir
    Path dir;

    /** So legt CMake seine Antwort in build/.cmake/api/v1/reply ab, auf das Noetige gekuerzt. */
    private Path reply(Path project, Path build) throws Exception {
        Path reply = Files.createDirectories(build.resolve(".cmake/api/v1/reply"));
        String exe = dev.gimbal.terminal.ShellRegistry.isWindows() ? ".exe" : "";
        Files.writeString(reply.resolve("index-2026-12-22.json"), """
                {"objects":[{"kind":"codemodel","jsonFile":"codemodel-v2-1.json"}]}""");
        Files.writeString(reply.resolve("codemodel-v2-1.json"), """
                {"paths":{"source":"%s","build":"%s"},"configurations":[{"name":"Debug","targets":[
                  {"name":"werkzeug","jsonFile":"target-werkzeug.json"},
                  {"name":"spiel","jsonFile":"target-spiel.json"},
                  {"name":"lib","jsonFile":"target-lib.json"}]}]}""".formatted(json(project), json(build)));
        Files.writeString(reply.resolve("target-werkzeug.json"), """
                {"type":"EXECUTABLE","artifacts":[{"path":"tools/werkzeug%s"}],"sources":[{"path":"tools/werkzeug.cpp"}]}""".formatted(exe));
        Files.writeString(reply.resolve("target-spiel.json"), """
                {"type":"EXECUTABLE","artifacts":[{"path":"spiel%s"}],"sources":[{"path":"src/main.cpp"},{"path":"src/welt.cpp"}]}""".formatted(exe));
        Files.writeString(reply.resolve("target-lib.json"), """
                {"type":"STATIC_LIBRARY","artifacts":[{"path":"liblib.a"}],"sources":[{"path":"lib/rechnen.cpp"}]}""");
        return reply;
    }

    private static String json(Path p) {
        return p.toString().replace("\\", "/");
    }

    @Test
    void cmakeTellsWhichProgramContainsTheFile() throws Exception {
        Path project = Files.createDirectories(dir.resolve("projekt"));
        Path welt = Files.createDirectories(project.resolve("src")).resolve("welt.cpp");
        Files.writeString(welt, "int x;");
        Path build = project.resolve(CompiledLaunch.CMAKE_BUILD);
        reply(project, build);
        String exe = dev.gimbal.terminal.ShellRegistry.isWindows() ? ".exe" : "";
        assertEquals(build.resolve("spiel" + exe), CompiledLaunch.cmakeProgram(build, welt).orElseThrow());
        Path tool = Files.createDirectories(project.resolve("tools")).resolve("werkzeug.cpp");
        Files.writeString(tool, "int main(){}");
        assertEquals(build.resolve("tools/werkzeug" + exe), CompiledLaunch.cmakeProgram(build, tool).orElseThrow());
        Path lib = Files.createDirectories(project.resolve("lib")).resolve("rechnen.cpp");
        Files.writeString(lib, "int f();");
        assertTrue(CompiledLaunch.cmakeProgram(build, lib).isEmpty(), "eine Bibliothek ist kein Programm, und es gibt zwei zur Wahl");
        assertTrue(CompiledLaunch.cmakeProgram(dir.resolve("nichts"), welt).isEmpty(), "ohne Antwort von CMake");
    }

    @Test
    void theTopmostCMakeListsIsTheProject() throws Exception {
        Path project = Files.createDirectories(dir.resolve("oben"));
        Files.writeString(project.resolve("CMakeLists.txt"), "project(x)");
        Path sub = Files.createDirectories(project.resolve("src/teil"));
        Files.writeString(project.resolve("src/CMakeLists.txt"), "add_executable(x a.cpp)");
        assertEquals(project.resolve("CMakeLists.txt"), CompiledLaunch.topmost(sub, "CMakeLists.txt"));
    }

    @Test
    void makeBuiltTheNewestProgram() throws Exception {
        Path project = Files.createDirectories(dir.resolve("mk"));
        String exe = dev.gimbal.terminal.ShellRegistry.isWindows() ? ".exe" : "";
        Path old = Files.writeString(project.resolve("alt" + exe), "");
        Path fresh = Files.writeString(Files.createDirectories(project.resolve("bin")).resolve("neu" + exe), "");
        Files.writeString(project.resolve("notiz.txt"), "");
        for (Path p : new Path[]{old, fresh}) p.toFile().setExecutable(true);
        long now = System.currentTimeMillis();
        Files.setLastModifiedTime(old, FileTime.fromMillis(now - 60_000));
        Files.setLastModifiedTime(fresh, FileTime.fromMillis(now));
        assertEquals(fresh, CompiledLaunch.newProgram(project, now - 5_000).orElseThrow());
        assertTrue(CompiledLaunch.newProgram(project, now + 60_000).isEmpty(), "nichts Neues gebaut");
    }
}
