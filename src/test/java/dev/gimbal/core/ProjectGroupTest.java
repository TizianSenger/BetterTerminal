package dev.gimbal.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Die Datei einer Projektgruppe und ihre Verwaltung. */
class ProjectGroupTest {
    @TempDir
    Path dir;

    @Test
    void readsRelativeAndAbsoluteFoldersAndWritesThemBack() throws Exception {
        Path other = Files.createDirectories(dir.resolve("elsewhere").resolve("docs"));
        Path file = dir.resolve("shop").resolve("shop.gimbal.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"folders\": [\"frontend\", {\"path\": \"backend\"}, \"" + other.toString().replace("\\", "\\\\") + "\", \"frontend\", \"\"]}");
        ProjectGroup g = ProjectGroup.load(file);
        assertEquals("shop", g.name(), "ohne Namen: der Dateiname");
        assertEquals(List.of(file.getParent().resolve("frontend"), file.getParent().resolve("backend"), other), g.folders(), "doppelte und leere fallen weg");
        new ProjectGroup("Shop", g.file(), g.folders()).save();
        String saved = Files.readString(file);
        assertTrue(saved.contains("\"frontend\"") && saved.contains("\"../elsewhere/docs\""), "relativ gespeichert: " + saved);
        assertEquals(g.folders(), ProjectGroup.load(file).folders());
        assertEquals("Shop", ProjectGroup.load(file).name());
    }

    @Test
    void refusesFilesWithoutFolders() throws Exception {
        Path file = Files.writeString(dir.resolve("leer.gimbal.json"), "{\"name\": \"Leer\", \"folders\": []}");
        assertThrows(IOException.class, () -> ProjectGroup.load(file));
        Path broken = Files.writeString(dir.resolve("kaputt.gimbal.json"), "{ kaputt");
        assertThrows(IOException.class, () -> ProjectGroup.load(broken));
        assertTrue(ProjectGroup.isGroupFile(Path.of("A.Gimbal.JSON")));
        assertFalse(ProjectGroup.isGroupFile(Path.of("package.json")));
    }

    @Test
    void findsTheFolderOfAPathAndTheCommonParent() {
        Path a = dir.resolve("work").resolve("frontend");
        Path b = dir.resolve("work").resolve("backend");
        Path inner = a.resolve("packages").resolve("ui");
        ProjectGroup g = new ProjectGroup("Shop", dir.resolve("work").resolve("shop.gimbal.json"), List.of(a, b, inner));
        assertEquals(inner, g.folderOf(inner.resolve("src").resolve("x.ts")).orElseThrow(), "der innerste gewinnt");
        assertEquals(b, g.folderOf(b.resolve("pom.xml")).orElseThrow());
        assertTrue(g.folderOf(dir.resolve("work")).isEmpty(), "der Elternordner gehoert nicht dazu");
        assertTrue(g.folderOf(dir.resolve("work").resolve("frontend-old")).isEmpty(), "nur ganze Namen");
        assertEquals(dir.resolve("work"), g.commonParent());
        assertEquals(List.of(a, b, inner, dir.resolve("x")), g.with(dir.resolve("x")).with(a).folders());
    }

    @Test
    void windowsIgnoresCase() {
        if (java.io.File.separatorChar != '\\') return;
        assertTrue(PathUtil.startsWith(Path.of("C:\\Work\\Shop\\src"), Path.of("c:\\work\\shop")));
        assertFalse(PathUtil.startsWith(Path.of("C:\\work\\shopping"), Path.of("c:\\work\\shop")));
        assertTrue(PathUtil.startsWith(Path.of("C:\\x"), Path.of("C:\\")));
    }

    @Test
    void openGroupsSurviveARestartAndBrokenOnesAreDropped() throws Exception {
        Path a = Files.createDirectories(dir.resolve("a"));
        Path b = Files.createDirectories(dir.resolve("b"));
        SettingsStore settings = new SettingsStore(dir.resolve("settings.json"));
        ProjectGroups groups = new ProjectGroups(settings);
        int[] changes = {0};
        groups.onChange(() -> changes[0]++);
        ProjectGroup g = groups.create("Both", dir.resolve("both.gimbal.json"), List.of(a, b, a));
        assertEquals(List.of(a, b), g.folders());
        assertEquals(g, ProjectGroups.containing(b.resolve("src")).orElseThrow());
        assertEquals(g, ProjectGroups.byFile(g.file()).orElseThrow());
        Path c = Files.createDirectories(dir.resolve("c"));
        g = groups.add(g, c);
        assertEquals(3, ProjectGroup.load(g.file()).folders().size(), "in der Datei gespeichert");
        assertEquals(2, changes[0]);
        Files.writeString(dir.resolve("broken.gimbal.json"), "kaputt");
        settings.update(s -> s.files.groups.add(dir.resolve("broken.gimbal.json").toString()));
        ProjectGroups again = new ProjectGroups(settings);
        assertEquals(List.of(g), again.all(), "nach dem Neustart wieder da, die kaputte faellt weg");
        again.close(g);
        assertTrue(ProjectGroups.containing(a).isEmpty());
        assertTrue(settings.get().files.groups.isEmpty());
        assertThrows(IOException.class, () -> again.create("Leer", dir.resolve("leer.gimbal.json"), List.of()));
    }
}
