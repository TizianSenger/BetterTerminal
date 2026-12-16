package dev.gimbal.editor;

import org.fxmisc.richtext.model.TwoDimensional.Bias;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Syntax-Farben fuer jede eingebaute Sprache: Dateiname, Beispiel und welche Stelle welche Farbe bekommt. */
class LanguageColorsTest {
    private static final LanguageRegistry LANGUAGES = new LanguageRegistry(null);

    static Stream<Arguments> samples() {
        return Stream.of(
                sample("java", "A.java", "public class A { // x\n  String s = \"t\"; }", "public", "keyword", "// x", "comment", "\"t\"", "string", "String", "type"),
                sample("kotlin", "a.kt", "fun main() { val s = \"t\" /* x */ }", "fun", "keyword", "\"t\"", "string", "/* x", "comment", "main", "function"),
                sample("groovy", "build.gradle", "def x = 'a' // x\nplugins {}", "def", "keyword", "'a'", "string", "// x", "comment"),
                sample("javascript", "a.js", "const a = `t ${b}`; // x", "const", "keyword", "`t", "string", "// x", "comment"),
                sample("typescript", "a.ts", "interface A { b: number } // x", "interface", "keyword", "number", "keyword", "// x", "comment"),
                sample("python", "a.py", "def f(x): # c\n    return \"\"\"t\"\"\"", "def", "keyword", "# c", "comment", "\"\"\"t", "string", "f(", "function"),
                sample("json", "a.json", "{\"k\": \"v\", \"n\": -1.5, \"b\": true}", "\"k\"", "attribute", "\"v\"", "string", "-1.5", "number", "true", "constant"),
                sample("html", "a.html", "<!-- c --><a href=\"x\">t</a>", "<!--", "comment", "<a", "tag", "href", "attribute", "\"x\"", "string"),
                sample("xml", "pom.xml", "<?xml version=\"1.0\"?><a b=\"c\">&amp;</a>", "<?xml", "annotation", "<a", "tag", "b=", "attribute", "&amp;", "constant"),
                sample("css", "a.css", "/* c */ .a { color: #fff; }", "/* c", "comment", ".a", "tag", "#fff", "number"),
                sample("markdown", "a.md", "# T\n\n**f** `c` [l](u)", "# T", "heading", "**f**", "keyword", "`c`", "string", "[l]", "function"),
                sample("yaml", "a.yml", "name: \"x\" # c\nan: true", "name", "attribute", "\"x\"", "string", "# c", "comment", "true", "constant"),
                sample("ini", "a.properties", "# c\nkey=wert\n[teil]", "# c", "comment", "key", "attribute", "[teil]", "heading"),
                sample("sql", "a.sql", "select * from t -- c\nwhere n = 'x'", "select", "keyword", "-- c", "comment", "'x'", "string"),
                sample("shell", "a.sh", "if [ -n \"$X\" ]; then # c\n  echo $Y; fi", "if", "keyword", "# c", "comment", "$Y", "constant", "\"$X\"", "string"),
                sample("powershell", "a.ps1", "function F { Get-Item $x # c\n}", "function", "keyword", "Get-Item", "function", "$x", "constant", "# c", "comment"),
                sample("batch", "a.bat", "REM c\nset X=1\necho %X%", "REM c", "comment", "set", "keyword", "%X%", "constant"),
                sample("c", "a.cpp", "#include <x>\nint main() { return 0; } // c", "#include", "annotation", "int", "keyword", "0", "number", "// c", "comment"),
                sample("csharp", "a.cs", "public class A { string s = \"t\"; } // c", "public", "keyword", "\"t\"", "string", "// c", "comment"),
                sample("go", "a.go", "func main() { x := nil } // c", "func", "keyword", "nil", "constant", "// c", "comment"),
                sample("rust", "a.rs", "fn main() { let s: i32 = 1; println!(\"t\"); } // c", "fn", "keyword", "i32", "type", "println!", "function", "// c", "comment"),
                sample("dockerfile", "Dockerfile", "# c\nFROM a\nENV X=$Y", "# c", "comment", "FROM", "keyword", "$Y", "constant"));
    }

    private static Arguments sample(String id, String file, String code, String... expected) {
        Map<String, String> map = new java.util.LinkedHashMap<>();
        for (int i = 0; i < expected.length; i += 2) map.put(expected[i], expected[i + 1]);
        return Arguments.of(id, file, code, map);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("samples")
    void colors(String id, String file, String code, Map<String, String> expected) {
        Language language = LANGUAGES.of(Path.of(file));
        assertEquals(id, language.id(), "Erkennung von " + file);
        var spans = new Highlighter(language).highlight(code);
        assertEquals(code.length(), spans.length());
        expected.forEach((part, style) -> {
            var at = spans.offsetToPosition(code.indexOf(part), Bias.Forward).getMajor();
            assertEquals(List.of("syn-" + style), List.copyOf(spans.getStyleSpan(at).getStyle()), "„" + part + "“");
        });
    }

    @Test
    void everyLanguageHasASample() {
        Set<String> tested = samples().map(a -> (String) a.get()[0]).collect(Collectors.toCollection(TreeSet::new));
        Set<String> builtIn = LANGUAGES.all().stream().filter(l -> l != Language.PLAIN).map(Language::id).collect(Collectors.toCollection(TreeSet::new));
        assertEquals(builtIn, tested);
    }
}
