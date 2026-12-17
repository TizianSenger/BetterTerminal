package dev.gimbal.terminal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OutputLocationsTest {
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = ';', quoteCharacter = '~', value = {
            "Java Laufzeit; ~	at demo.shop.App$Inner.main(App.java:55)~; demo/shop/App.java; 55",
            "Java Modul; ~	at app/demo.App.run(App.java:7)~; demo/App.java; 7",
            "Java ohne Paket; ~	at App.main(App.java:3)~; App.java; 3",
            "javac; ~src/App.java:12: error: ';' expected~; src/App.java; 12",
            "Maven; ~[ERROR] /C:/mein projekt/src/App.java:[8,20] incompatible types~; C:/mein projekt/src/App.java; 8",
            "Python; ~  File \"C:\\x y\\a.py\", line 4, in <module>~; C:\\x y\\a.py; 4",
            "Node; ~    at lauf (C:\\x\\a.js:5:11)~; C:\\x\\a.js; 5",
            "Node Module; ~    at file:///C:/x/a.mjs:5:11~; C:/x/a.mjs; 5",
            "Node Kopfzeile; ~C:\\x\\a.js:5~; C:\\x\\a.js; 5",
            "TypeScript; ~src/a.ts(5,3): error TS2322: Type~; src/a.ts; 5",
            "C# Compiler; ~C:\\x\\A.cs(9,13): error CS0029: Cannot~; C:\\x\\A.cs; 9",
            "C# Laufzeit; ~   at Demo.Main() in C:\\x\\A.cs:line 9~; C:\\x\\A.cs; 9",
            "gcc; ~main.c:4:15: error: expected~; main.c; 4",
            "Go; ~./main.go:6:17: cannot use~; ./main.go; 6",
            "Go Absturz; ~	C:/x/main.go:6 +0x1d~; C:/x/main.go; 6",
            "Rust; ~  --> src/main.rs:2:18~; src/main.rs; 2",
            "PowerShell; ~In C:\\x\\a.ps1:3 Zeichen:5~; C:\\x\\a.ps1; 3",
            "Bash; ~a.sh: line 7: foo: command not found~; a.sh; 7"})
    void readsFormatsOfEveryTool(String tool, String output, String file, int line) {
        OutputLocations.Mention m = OutputLocations.mention(output).orElseThrow();
        assertEquals(file, m.file());
        assertEquals(line, m.line());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Listening on 127.0.0.1:8080", "Started at 12:34:56", "https://example.com:443/x", "Tests run: 3, Failures: 0", "BUILD FAILURE"})
    void ignoresOrdinaryText(String line) {
        assertTrue(OutputLocations.find(List.of(line), Path.of("").toAbsolutePath()).isEmpty(), line);
    }

    @Test
    void neverAsksOtherComputers(@TempDir Path dir) {
        if (!ShellRegistry.isWindows()) return;
        assertTrue(dev.gimbal.core.PathUtil.otherComputer(dir.resolve("\\\\boese\\x\\a.js"), dir));
        assertFalse(dev.gimbal.core.PathUtil.otherComputer(dir.resolve("a.js"), dir));
        Path share = Path.of("\\\\firma\\projekte\\app");
        assertFalse(dev.gimbal.core.PathUtil.otherComputer(share.resolve("src\\a.js"), share), "das Projekt liegt selbst dort");
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), () -> OutputLocations.find(List.of("\\\\192.0.2.1\\x\\a.js:5: kaputt"), dir));
    }

    @Test
    void hugeLinesDoNotStall() {
        String line = "(a b".repeat(200_000) + ".js:5";
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), () -> OutputLocations.mention(line));
    }

    @Test
    void mapsToFilesOfTheProject(@TempDir Path dir) throws Exception {
        Path app = dir.resolve("src/main/java/demo/App.java");
        Path other = dir.resolve("src/main/java/anders/App.java");
        for (Path p : List.of(app, other, dir.resolve("target/demo/App.java"))) {
            Files.createDirectories(p.getParent());
            Files.createFile(p);
        }
        List<OutputLocations.Location> found = OutputLocations.find(List.of(
                "Exception in thread \"main\" java.lang.IllegalStateException: kaputt",
                "\tat java.base/java.util.Objects.requireNonNull(Objects.java:233)",
                "\tat demo.App.main(App.java:55)",
                "\tat anders.App.los(App.java:9)",
                "\tat demo.App.main(App.java:55)"), dir);
        assertEquals(List.of(app, other), found.stream().map(OutputLocations.Location::file).toList(), "Bibliotheken und Doppeltes fallen weg");
        assertEquals(55, found.get(0).line());
        assertTrue(OutputLocations.find("App.java:1", dir).isEmpty(), "mehrdeutiger Name wird nicht geraten");
    }
}
