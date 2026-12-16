package dev.gimbal.terminal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class InstalledTest {
    @Test
    void findsTheProgramOfACommandLine() {
        assertEquals("python", Installed.program("python {file}"));
        assertEquals("mvn", Installed.program("  mvn test"));
        assertEquals("", Installed.program("& {file}"), "PowerShell ruft die Datei selbst auf");
        assertEquals("", Installed.program("cmd /c {file}"));
        assertEquals("", Installed.program("./mvnw test"), "Skripte im Projekt");
        assertEquals("", Installed.program(".\\gradlew.bat build"));
        assertEquals("", Installed.program(null));
    }

    @Test
    void explainsMissingPrograms() {
        assertTrue(Installed.problem("gimbal-gibt-es-nicht-4711 --x").orElseThrow().contains("was not found"));
        assertTrue(Installed.problem("cmd /c x").isEmpty());
        String java = ShellRegistry.isWindows() ? "java.exe" : "java";
        if (ShellRegistry.findOnPath(java).isPresent()) assertTrue(Installed.problem("java -version").isEmpty());
        Installed.problem("python x").ifPresent(p -> assertTrue(p.contains("python.org"), p));
    }
}
