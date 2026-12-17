package dev.gimbal.search;

import dev.gimbal.search.ProjectSearch.FileHits;
import dev.gimbal.search.ProjectSearch.Hit;
import dev.gimbal.search.ProjectSearch.Query;
import dev.gimbal.search.ProjectSearch.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import static org.junit.jupiter.api.Assertions.*;

class ProjectSearchTest {
    @Test
    void endlessExpressionStopsWhenTheSearchIsOver(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("a.txt"), "a".repeat(60) + "b");
        long end = System.nanoTime() + 500_000_000L;
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () ->
                ProjectSearch.run(dir, new ProjectSearch.Query("(a+)+$", false, false, true, "", ""), () -> System.nanoTime() > end));
    }

    @Test
    void unfinishedGlobAndByteOrderMark(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("a.txt"), "\uFEFFhallo");
        var r = ProjectSearch.run(dir, new ProjectSearch.Query("hallo", false, false, false, "*.{txt,md", ""), () -> false);
        assertEquals(0, r.files().get(0).hits().get(0).column());
    }

    @TempDir
    Path dir;

    private Path write(String name, String text) throws Exception {
        Path p = dir.resolve(name);
        Files.createDirectories(p.getParent());
        return Files.writeString(p, text);
    }

    private Result search(Query q) throws Exception {
        return ProjectSearch.run(dir, q, () -> false);
    }

    private static List<String> names(Result r) {
        return r.files().stream().map(f -> f.file().getFileName().toString()).toList();
    }

    @Test
    void findsTextWithLineAndColumn() throws Exception {
        write("src/Main.java", "class Main {\n    void zaehlen() {}\n    int Zaehlen;\n}\n");
        write("src/Other.txt", "nichts\r\n  zaehlen hier\r\n");
        Result r = search(new Query("zaehlen"));
        assertEquals(List.of("Main.java", "Other.txt"), names(r), "sortiert nach Pfad");
        Hit first = r.files().get(0).hits().get(0);
        assertEquals(2, first.line());
        assertEquals(9, first.column());
        assertEquals(7, first.length());
        assertEquals("zaehlen", first.text().substring(first.textOffset(), first.textOffset() + first.length()));
        assertEquals(3, r.hits(), "ohne Gross-/Kleinschreibung auch Zaehlen");
        Hit windows = r.files().get(1).hits().get(0);
        assertEquals(2, windows.line());
        assertFalse(windows.text().endsWith("\r"));
        assertEquals("3 results in 2 files", ProjectSearch.describe(r));
    }

    @Test
    void honoursCaseWordAndRegex() throws Exception {
        write("a.txt", "Name name names rename\n");
        assertEquals(1, search(new Query("Name", true, false, false, "", "")).hits());
        assertEquals(2, search(new Query("name", false, true, false, "", "")).hits(), "names und rename sind andere Woerter");
        assertEquals(4, search(new Query("na[m]e", false, false, true, "", "")).hits(), "Regex: Name, name, names, rename");
        assertEquals(0, search(new Query("na[m]e", false, false, false, "", "")).hits(), "ohne Regex woertlich");
        assertThrows(PatternSyntaxException.class, () -> ProjectSearch.compile(new Query("(", false, false, true, "", "")));
        assertTrue(ProjectSearch.explain(new PatternSyntaxException("Unclosed group", "(", 1)).startsWith("Invalid regular expression"));
    }

    @Test
    void filtersFilesAndSkipsJunk() throws Exception {
        write("src/App.java", "ziel");
        write("src/app.js", "ziel");
        write("test/AppTest.java", "ziel");
        write("node_modules/lib/x.js", "ziel");
        write("target/gen/G.java", "ziel");
        Files.write(dir.resolve("bild.bin"), new byte[]{'z', 'i', 'e', 'l', 0, 1, 2});
        assertEquals(java.util.Set.of("app.js", "App.java", "AppTest.java"), java.util.Set.copyOf(names(search(new Query("ziel")))),
                "ohne node_modules, target und Binaerdateien");
        assertEquals(List.of("App.java", "AppTest.java"), names(search(new Query("ziel", false, false, false, "*.java", ""))));
        assertEquals(List.of("App.java"), names(search(new Query("ziel", false, false, false, "*.java", "test/"))));
        assertEquals(java.util.Set.of("app.js", "App.java"), java.util.Set.copyOf(names(search(new Query("ziel", false, false, false, "src/**", "")))));
        assertEquals(List.of("AppTest.java"), names(search(new Query("ziel", false, false, false, "{test,docs}", ""))));
    }

    @Test
    void stopsWhenCancelledOrFull() throws Exception {
        write("a.txt", "x ".repeat(ProjectSearch.MAX_HITS + 10));
        write("b.txt", "x");
        Result full = search(new Query("x"));
        assertTrue(full.truncated());
        assertEquals(ProjectSearch.MAX_HITS, full.hits());
        assertTrue(ProjectSearch.describe(full).contains("stopped"));
        assertEquals(0, ProjectSearch.run(dir, new Query("x"), () -> true).hits());
        assertEquals("No results in 2 files", ProjectSearch.describe(search(new Query("nirgends"))));
    }

    @Test
    void cutsLongLinesAroundTheMatch() {
        String line = "a".repeat(1000) + "TREFFER" + "b".repeat(1000);
        List<Hit> hits = ProjectSearch.search(line, Pattern.compile("TREFFER"), 10);
        Hit h = hits.get(0);
        assertTrue(h.text().length() < 300);
        assertEquals("TREFFER", h.text().substring(h.textOffset(), h.textOffset() + 7));
        assertEquals(1000, h.column());
        assertTrue(ProjectSearch.search("aaa", Pattern.compile("x*"), 10).isEmpty(), "leere Treffer zaehlen nicht");
    }

    @Test
    void usesGitFileListInRepositories() throws Exception {
        Process init = new ProcessBuilder("git", "init", "-q").directory(dir.toFile()).start();
        assertEquals(0, init.waitFor());
        write(".gitignore", "geheim/\n");
        write("geheim/a.txt", "ziel");
        write("offen/b.txt", "ziel");
        List<FileHits> found = search(new Query("ziel")).files();
        assertEquals(List.of("b.txt"), found.stream().map(f -> f.file().getFileName().toString()).toList());
    }

    private static ProjectSearch.Glob glob(String text) {
        return ProjectSearch.globs(text).get(0);
    }

    @Test
    void convertsGlobs() {
        assertTrue(glob("*.java").matches("src/a/B.java"));
        assertFalse(glob("src/*.java").matches("src/a/B.java"));
        assertTrue(glob("src/**/*.java").matches("src/a/B.java"));
        assertTrue(glob("src/**/*.java").matches("src/B.java"));
        assertTrue(glob("?.md").matches("docs/a.md"));
        assertFalse(glob("?.md").matches("docs/ab.md"));
        assertEquals(2, ProjectSearch.globs(" *.java , ./docs/ ,").size());
    }
}
