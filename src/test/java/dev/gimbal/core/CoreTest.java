package dev.gimbal.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CoreTest {
    @Test
    void fuzzyPrefersExactAndWordStarts() {
        List<String> files = List.of("src/main/Foo.java", "src/GitMonitor.java", "docs/digital.md", "src/git/GitBar.java");
        assertEquals("src/git/GitBar.java", Fuzzy.filter("gitbar", files, s -> s, 5).get(0));
        assertEquals("src/GitMonitor.java", Fuzzy.filter("gm", files, s -> s, 5).get(0));
        assertTrue(Fuzzy.filter("zzz", files, s -> s, 5).isEmpty());
        assertEquals(-1, Fuzzy.score("ba", "ab"));
    }

    @Test
    void manyChangesEndUpOnDiskOnTheirOwn(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("settings.json");
        SettingsStore store = new SettingsStore(f);
        // Wie ein Schieberegler: viele Schritte kurz hintereinander, geschrieben wird gesammelt im Hintergrund
        for (int size = 10; size <= 30; size++) {
            int s = size;
            store.update(x -> x.terminal.fontSize = s);
        }
        assertFalse(Files.exists(f), "noch nicht sofort geschrieben");
        long end = System.nanoTime() + 3_000_000_000L;
        while (!Files.exists(f) && System.nanoTime() < end) Thread.sleep(20);
        assertEquals(30, new SettingsStore(f).get().terminal.fontSize);
    }

    @Test
    void settingsSurviveRestartAndNotify(@TempDir Path dir) {
        Path f = dir.resolve("settings.json");
        SettingsStore store = new SettingsStore(f);
        int[] calls = {0};
        Runnable stop = store.onChange(s -> calls[0]++);
        store.update(s -> s.git.hiddenSegments.add("stash"));
        stop.run();
        store.update(s -> s.terminal.fontSize = 18);
        store.flush();
        assertEquals(1, calls[0]);
        Settings again = new SettingsStore(f).get();
        assertEquals(18, again.terminal.fontSize);
        assertEquals(List.of("stash"), again.git.hiddenSegments);
    }

    @Test
    void toleratesBrokenAndOddFiles(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("settings.json");
        Files.writeString(f, "{ kaputt");
        assertEquals(14, new SettingsStore(f).get().terminal.fontSize);
        assertTrue(Files.exists(dir.resolve("settings.json.broken")));

        Files.writeString(f, "{\"git\":null,\"terminal\":{\"fontSize\":9999,\"cursorStyle\":\"QUATSCH\"},\"neu\":1}");
        Settings s = new SettingsStore(f).get();
        assertEquals(48, s.terminal.fontSize);
        assertEquals(Settings.CursorStyle.BAR, s.terminal.cursorStyle);
        assertTrue(s.git.promptEnabled);
    }

    @Test
    void survivesNullsAndNonsenseInFiles(@TempDir Path dir) throws IOException {
        Path f = dir.resolve("settings.json");
        Files.writeString(f, "{\"version\":6,\"window\":{\"width\":0,\"height\":-5},\"keybindings\":{\"a\":null},"
                + "\"home\":{\"todos\":[null,{\"text\":null},{\"text\":\"ok\"}],\"projectHues\":{\"x\":null},\"tiles\":[null,{\"id\":\"clock\",\"width\":99,\"column\":50}]}}");
        Settings s = new SettingsStore(f).get();
        assertEquals(480, s.window.width);
        assertTrue(s.keybindings.isEmpty() && s.home.projectHues.isEmpty());
        assertEquals(1, s.home.todos.size());
        assertEquals(0, s.home.tiles.get(0).column);
        Json.write(f, s);
        try (var files = Files.list(dir)) {
            assertEquals(List.of(f), files.toList(), "keine Reste neben der Datei");
        }
    }

    @Test
    void replacesOnlyTheUntouchedHomeLayout() {
        Settings old = new Settings();
        old.version = 4;
        old.home.tiles = new java.util.ArrayList<>(List.of(new Settings.Tile("weather", 4, 2), new Settings.Tile("clock", 2, 2),
                new Settings.Tile("week", 4, 2), new Settings.Tile("terminals", 2, 2), new Settings.Tile("repos", 4, 2),
                new Settings.Tile("folders", 2, 2), new Settings.Tile("todo", 2, 3), new Settings.Tile("notes", 2, 3), new Settings.Tile("system", 2, 2)));
        SettingsStore.migrate(old);
        assertNull(old.home.tiles, "nie geaendert: neue Anordnung");
        Settings own = new Settings();
        own.version = 4;
        own.home.tiles = new java.util.ArrayList<>(List.of(new Settings.Tile("clock", 2, 1)));
        SettingsStore.migrate(own);
        assertEquals(List.of("clock", "projects", "files"), own.home.tiles.stream().map(t -> t.id).toList(), "eigene Anordnung bleibt");
    }

    @Test
    void ownHomeLayoutGetsProjectsBelowTheWeather() {
        Settings s = new Settings();
        s.version = 5;
        s.weather.city = "Hamburg";
        s.home.tiles = new java.util.ArrayList<>(List.of(new Settings.Tile("todo", 2, 3), new Settings.Tile("clock", 2, 2), new Settings.Tile("files", 3, 2)));
        SettingsStore.migrate(s);
        assertEquals(List.of("weather", "clock", "projects", "files", "todo"), s.home.tiles.stream().map(t -> t.id).toList());
        assertEquals(3, s.home.tiles.get(3).width, "Groessen bleiben");
        SettingsStore.migrate(s);
        assertEquals(5, s.home.tiles.size(), "nur einmal");
    }

    @Test
    void migratesThemeNamesFromNox() {
        Settings s = new Settings();
        s.version = 1;
        s.appearance.theme = "nox-midnight";
        SettingsStore.migrate(s);
        assertEquals("gimbal-ink", s.appearance.theme, "ueber Gimbal Dark zum neuen Standard");
        s.appearance.theme = "gimbal-dark";
        SettingsStore.migrate(s);
        assertEquals("gimbal-dark", s.appearance.theme, "wer danach bewusst Dark waehlt, behaelt es");
        s.appearance.theme = "nox-light";
        SettingsStore.migrate(s);
        assertEquals("gimbal-light", s.appearance.theme);
        assertEquals(Settings.VERSION, s.version);
    }
}
