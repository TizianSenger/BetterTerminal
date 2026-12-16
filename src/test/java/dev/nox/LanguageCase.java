package dev.nox;

import dev.nox.lsp.LspService;
import dev.nox.lsp.ServerSpec;
import org.junit.jupiter.api.Assumptions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Ein Beispiel je Sprache, an dem Server und Oberflaeche geprueft werden. Neue Sprache mit Server = neue Zeile in
 * {@link #all()}; dass keine fehlt, prueft LanguageServerTest.
 *
 * @param name       Anzeige im Testbericht
 * @param language   ID aus languages.json
 * @param file       Pfad im Testprojekt
 * @param extra      weitere Dateien, die das Projekt braucht
 * @param source     Quelltext, {@code |} ist der Cursor
 * @param error      Teil der erwarteten Meldung; null, wenn der Server von sich aus keine Fehler meldet
 * @param completion erwarteter Vorschlag; null, wenn es ohne weitere Angaben keinen gibt
 */
public record LanguageCase(String name, String language, String file, Map<String, String> extra, String source,
                           String error, String completion) {

    public static Stream<LanguageCase> all() {
        return Stream.of(
                new LanguageCase("Java", "java", "Demo.java", Map.of(), """
                        class Demo {
                            void test() {
                                int zahl = "text";
                                "x".toUpper|
                            }
                        }
                        """, "cannot convert", "toUpperCase"),
                new LanguageCase("Python", "python", "demo.py", Map.of(), """
                        zahl: int = "text"
                        name = "x"
                        name.upp|
                        """, "not assignable", "upper"),
                new LanguageCase("TypeScript", "typescript", "demo.ts", Map.of(), """
                        let zahl: number = "text";
                        [1].forE|
                        """, "not assignable", "forEach"),
                new LanguageCase("JavaScript", "javascript", "demo.js", Map.of(), """
                        const wort = "x";
                        wort.toUpp|
                        """, null, "toUpperCase"),
                new LanguageCase("HTML", "html", "demo.html", Map.of(), "<!DOCTYPE html>\n<html>\n<bod|\n</html>\n", null, "body"),
                new LanguageCase("CSS", "css", "demo.css", Map.of(), "a { background-c| }\nb { : }\n", "expected", "background-color"),
                new LanguageCase("SCSS", "css", "demo.scss", Map.of(), "$farbe: red;\na { color: $far| }\nb { : }\n", "expected", "$farbe"),
                new LanguageCase("Less", "css", "demo.less", Map.of(), "@farbe: red;\na { color: @far| }\nb { : }\n", "expected", "@farbe"),
                new LanguageCase("JSON", "json", "demo.json", Map.of(), "{ \"a\": | }\n", "expected", null),
                new LanguageCase("YAML", "yaml", "demo.yml", Map.of(), "a: [1, 2\nb: |\n", "flow", null),
                new LanguageCase("Bash", "shell", "demo.sh", Map.of(), "meine_funktion() { echo hi; }\nmeine_|\n", null, "meine_funktion"),
                new LanguageCase("Go", "go", "main.go", Map.of("go.mod", "module demo\n\ngo 1.21\n"), """
                        package main

                        import "strings"

                        func main() {
                        \tvar zahl int = "text"
                        \t_ = zahl
                        \tstrings.ToUpp|
                        }
                        """, "cannot use", "ToUpper"),
                new LanguageCase("Rust", "rust", "src/main.rs", Map.of("Cargo.toml",
                        "[package]\nname = \"demo\"\nversion = \"0.1.0\"\nedition = \"2021\"\n"), """
                        fn main() {
                            let zahl: i32 = "text";
                            let name = String::new();
                            name.to_upper|
                        }
                        """, "expected", "to_uppercase"),
                new LanguageCase("C#", "csharp", "Demo.cs", Map.of("demo.csproj",
                        "<Project Sdk=\"Microsoft.NET.Sdk\"><PropertyGroup><TargetFramework>net8.0</TargetFramework></PropertyGroup></Project>"), """
                        class Demo {
                            void Test() {
                                int zahl = "text";
                                "x".ToUpp|
                            }
                        }
                        """, "cannot implicitly convert", "ToUpper"),
                new LanguageCase("C++", "c", "demo.cpp", Map.of(), """
                        struct Punkt { int breite; };
                        int main() {
                            int zahl = "text";
                            Punkt p;
                            p.brei|
                        }
                        """, "cannot initialize", "breite"),
                new LanguageCase("C", "c", "demo.c", Map.of(), """
                        struct punkt { int breite; };
                        int main(void) {
                            struct punkt p;
                            unbekannt();
                            p.brei|
                        }
                        """, "undeclared", "breite"));
    }

    /** Legt das Testprojekt an und liefert die Datei. */
    public Path write(Path dir) throws IOException {
        for (var e : extra.entrySet()) Files.writeString(dir.resolve(e.getKey()), e.getValue());
        Path f = dir.resolve(file);
        Files.createDirectories(f.getParent());
        return Files.writeString(f, text());
    }

    public String text() {
        return source.replace("|", "");
    }

    /** Wortanfang vor dem Cursor; dort fragt auch der Editor nach, wenn am Cursor selbst nichts kommt. */
    public int wordStart() {
        int i = caret();
        while (i > 0 && (Character.isLetterOrDigit(source.charAt(i - 1)) || "$@-_".indexOf(source.charAt(i - 1)) >= 0)) i--;
        return i;
    }

    public int caret() {
        return source.indexOf('|');
    }

    /** Macht die mitgelieferten Server bekannt, die scripts/fetch-bundle.ps1 geholt hat. */
    public static void useBundle() {
        Path bundle = Path.of(".cache/bundle").toAbsolutePath();
        if (Files.isDirectory(bundle)) System.setProperty("nox.bundle", bundle.toString());
    }

    /** Ueberspringt den Test, wenn es den Server auf diesem Rechner nicht gibt, z. B. ohne installiertes Go. */
    public void assumeInstalled(LspService lsp, Path dir) {
        ServerSpec spec = lsp.specs().stream().filter(s -> s.languages().contains(language)).findFirst().orElseThrow();
        Assumptions.assumeTrue(spec.command().apply(dir).isPresent(), "Sprachserver fehlt. Einrichten mit: " + spec.installHint());
    }

    @Override
    public String toString() {
        return name;
    }
}
