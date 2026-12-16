package dev.gimbal.lsp;

import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.Range;
import org.eclipse.lsp4j.TextEdit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TextEditsTest {
    private static TextEdit edit(int l1, int c1, int l2, int c2, String text) {
        return new TextEdit(new Range(new Position(l1, c1), new Position(l2, c2)), text);
    }

    @Test
    void convertsPositionsBothWays() {
        String text = "ab\n\nxyz";
        for (int i = 0; i <= text.length(); i++) assertEquals(i, TextEdits.offset(text, TextEdits.position(text, i)), "Stelle " + i);
        assertEquals(new Position(1, 0), TextEdits.position(text, 3));
        assertEquals(2, TextEdits.offset(text, new Position(0, 99)));
        assertEquals(text.length(), TextEdits.offset(text, new Position(9, 0)));
    }

    @Test
    void appliesSeveralEditsAtOnce() {
        assertEquals("XX b YY\nneu", TextEdits.apply("a b c\nalt",
                List.of(edit(0, 0, 0, 1, "XX"), edit(1, 0, 1, 3, "neu"), edit(0, 4, 0, 5, "YY"))));
        assertEquals("12a", TextEdits.apply("a", List.of(edit(0, 0, 0, 0, "1"), edit(0, 0, 0, 0, "2"))));
    }

    @Test
    void expandsSnippets() {
        assertEquals(new TextEdits.Snippet("println(x)", 8, 9), TextEdits.snippet("println(${1:x})${0}"));
        assertEquals(new TextEdits.Snippet("foo()", 5, 5), TextEdits.snippet("foo()$0"));
        assertEquals(new TextEdits.Snippet("a$b {}", 6, 6), TextEdits.snippet("a\\$b {\\}"));
        assertEquals(new TextEdits.Snippet("for (String s : list)", 5, 11), TextEdits.snippet("for (${1:${2:String}} ${3:s} : ${4:list})"));
    }

    @Test
    void findsOutermostProjectInsideRepository(@TempDir Path dir) throws Exception {
        Path repo = Files.createDirectories(dir.resolve("repo"));
        Files.createDirectory(repo.resolve(".git"));
        Path src = Files.createDirectories(repo.resolve("eltern/modul/src"));
        Files.createFile(dir.resolve("pom.xml")); // ausserhalb des Repositorys: zaehlt nicht
        Files.createFile(repo.resolve("eltern/pom.xml"));
        Files.createFile(repo.resolve("eltern/modul/pom.xml"));
        assertEquals(repo.resolve("eltern"), LspService.findRoot(src.resolve("A.java"), List.of("pom.xml")));
        assertEquals(src, LspService.findRoot(src.resolve("a.go"), List.of("go.mod")));
        Files.createFile(repo.resolve("Loesung.sln"));
        assertEquals(repo, LspService.findRoot(src.resolve("A.cs"), List.of("*.sln")));
    }
}
