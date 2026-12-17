package dev.gimbal.editor;

import dev.gimbal.core.TextFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EditorLogicTest {
    private final LanguageRegistry languages = new LanguageRegistry(null);

    private String styleAt(String file, String text, String needle) {
        var spans = new Highlighter(languages.of(Path.of(file))).highlight(text);
        int at = text.indexOf(needle);
        assertTrue(at >= 0);
        return String.join(" ", spans.getStyleSpan(spans.offsetToPosition(at,
                org.fxmisc.richtext.model.TwoDimensional.Bias.Forward).getMajor()).getStyle());
    }

    @Test
    void everyLanguageCompilesAndSurvivesHugeTokens() {
        String evil = "\"" + "a\\\"".repeat(40_000) + "\n/*" + "x*".repeat(100_000) + "\n<a " + "b='c' ".repeat(20_000) + "\n"
                + "#".repeat(50_000) + "\n" + "[(".repeat(20_000);
        for (Language l : languages.all()) {
            var spans = assertTimeoutPreemptively(Duration.ofSeconds(20), () -> new Highlighter(l).highlight(evil), l.name());
            assertEquals(evil.length(), spans.length(), l.name());
        }
    }

    @Test
    void colorsJava() {
        String code = "public class A { // class\n String s = \"int // x\"; int n = 0x1F; @Override void run() { foo(); } }";
        assertEquals("syn-keyword", styleAt("A.java", code, "public"));
        assertEquals("syn-comment", styleAt("A.java", code, "// class"));
        assertEquals("syn-string", styleAt("A.java", code, "\"int"));
        assertEquals("syn-number", styleAt("A.java", code, "0x1F"));
        assertEquals("syn-annotation", styleAt("A.java", code, "@Override"));
        assertEquals("syn-function", styleAt("A.java", code, "foo"));
        assertEquals("syn-type", styleAt("A.java", code, "String"));
    }

    @Test
    void colorsOtherLanguages() {
        assertEquals("syn-attribute", styleAt("a.json", "{\"key\": \"wert\"}", "\"key"));
        assertEquals("syn-string", styleAt("a.json", "{\"key\": \"wert\"}", "\"wert"));
        assertEquals("syn-tag", styleAt("pom.xml", "<a b=\"c\">", "<a"));
        assertEquals("syn-attribute", styleAt("pom.xml", "<a b=\"c\">", "b="));
        assertEquals("syn-string", styleAt("a.py", "x = '''a\nb''' # c", "'''a"));
        assertEquals("syn-keyword", styleAt("a.sql", "Select * from t", "Select"));
        assertEquals("syn-function", styleAt("a.ps1", "Get-ChildItem $x", "Get-"));
        assertEquals("syn-heading", styleAt("README.md", "# Titel", "# Titel"));
        assertEquals("syn-attribute", styleAt("a.yml", "name: wert", "name"));
        assertEquals("Dockerfile", languages.of(Path.of("Dockerfile")).name());
        assertSame(Language.PLAIN, languages.of(Path.of("unbekannt.xyz")));
    }

    @Test
    void keepsEncodingBomAndLineEndings() throws IOException {
        for (byte[] original : List.of(
                "ä\r\nb\r\n".getBytes(StandardCharsets.UTF_8),
                "ä\nb".getBytes(StandardCharsets.UTF_8),
                "\uFEFFä\r\n".getBytes(StandardCharsets.UTF_8),
                "\uFEFFä\r\n".getBytes(StandardCharsets.UTF_16LE),
                "Größe €".getBytes(Charset.forName("windows-1252")),
                new byte[]{'a', (byte) 0x81, 'b'})) {
            TextFile t = TextFile.decode(original);
            assertFalse(t.text().contains("\r"));
            assertFalse(t.text().startsWith("\uFEFF"));
            assertArrayEquals(original, t.encode(t.text()));
        }
        assertEquals("Größe €", TextFile.decode("Größe €".getBytes(Charset.forName("windows-1252"))).text());
        assertThrows(IOException.class, () -> TextFile.decode(new byte[]{1, 0, 2}));
    }

    @Test
    void mixedLineEndingsFollowTheMajority() throws IOException {
        assertFalse(TextFile.decode("a\nb\nc\r\nd\n".getBytes(StandardCharsets.UTF_8)).crlf(), "eine Ausreisser-Zeile");
        assertTrue(TextFile.decode("a\r\nb\r\nc\n".getBytes(StandardCharsets.UTF_8)).crlf());
        assertEquals("a\nb", TextFile.decode("a\rb".getBytes(StandardCharsets.UTF_8)).text(), "sonst gilt die Datei gleich als geaendert");
    }

    @Test
    void switchesToUtf8InsteadOfLosingCharacters(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("alt.txt");
        Files.write(f, "Größe".getBytes(Charset.forName("windows-1252")));
        TextFile saved = TextFile.load(f).save(f, "Größe 😀");
        assertEquals(StandardCharsets.UTF_8, saved.charset());
        assertEquals("Größe 😀", Files.readString(f));
        assertFalse(saved.changedOnDisk(f));
    }

    @Test
    void findsFoldableRegions() {
        assertEquals(java.util.Map.of(0, 3, 1, 2), Folding.regions(List.of("class A {", "    void b() {", "        c();", "    }", "}", "", "x"), false));
        assertEquals(java.util.Map.of(0, 5, 2, 3, 4, 5), Folding.regions(List.of("# A", "", "## B", "text", "## C", "text", "# D"), true));
        assertEquals(java.util.Map.of(0, 3), Folding.regions(List.of("# A", "```sh", "# kein Titel", "```"), true));
    }

    @Test
    void suggestsNearbyWordsFirst() {
        String text = "personList personName\n\n\n per\n personAge";
        int caret = text.indexOf(" per\n") + 4;
        assertEquals(List.of("personAge", "personName", "personList", "permits"),
                CompletionPopup.words("per", text, caret, List.of("permits", "class")).stream().map(CompletionPopup.Proposal::label).toList());
    }
}
