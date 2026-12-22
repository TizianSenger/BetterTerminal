package dev.gimbal;

import dev.gimbal.editor.EditorTab;
import dev.gimbal.home.HomeTab;
import dev.gimbal.terminal.TerminalTab;
import dev.gimbal.ui.GimbalTab;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Gimbal beenden und wieder starten: Die Tabs liegen wieder in ihren Projekten. */
class RestoreTabsTest {
    private static final String SETTINGS = "{\"version\":5,\"lsp\":{\"enabled\":false},\"window\":{\"openHomeOnStart\":%s,\"restoreTabs\":%s}}";

    @TempDir(cleanup = CleanupMode.NEVER) // die Shell haelt den Ordner noch kurz offen
    Path temp;

    private static List<String> titles(TestApp app) {
        return app.window.tabs().stream().map(t -> t.titleProperty().get()).toList();
    }

    private static Path write(Path file, String text) throws Exception {
        Files.createDirectories(file.getParent());
        return Files.writeString(file, text);
    }

    @Test
    void reopensFilesAndTerminalsInTheirSpaces() throws Exception {
        Path dir = temp.toRealPath();
        Path shop = write(dir.resolve("shop/pom.xml"), "<project/>").getParent();
        Path blog = write(dir.resolve("blog/package.json"), "{}").getParent();
        Path till = write(shop.resolve("Kasse.java"), "class Kasse {}\n");
        Path gone = write(blog.resolve("weg.js"), "1\n");

        TestApp first = TestApp.start(dir, SETTINGS.formatted("true", "true"));
        Fx.run(() -> first.window.openFile(gone));
        Fx.run(() -> first.window.openTerminal(null, blog));
        Fx.await("Shell bereit", 20, () -> first.active() instanceof TerminalTab t && t.isIdle());
        Fx.run(() -> first.window.openFile(till));
        first.close();
        Files.delete(gone);

        TestApp second = TestApp.start(dir, SETTINGS.formatted("true", "true"));
        Fx.run(() -> {
            assertInstanceOf(HomeTab.class, second.active(), "Startseite wie eingestellt");
            assertEquals(List.of("Start", "blog", "Kasse.java"), titles(second), "geloeschte Datei fehlt einfach");
            assertTrue(second.window.isProjectOpen(shop) && second.window.isProjectOpen(blog), "beide Spaces sind da");
            TerminalTab sleeping = (TerminalTab) second.window.tabs().get(1);
            assertNull(sleeping.view().session(), "die Shell startet erst beim Ansehen");
            second.window.selectSpace(blog);
        });
        Fx.await("Terminal im alten Ordner", 20, () -> second.active() instanceof TerminalTab t && t.isIdle()
                && t.directory().orElseThrow().equals(blog));
        Fx.run(() -> second.window.selectSpace(shop));
        Fx.await("Datei geladen", 5, () -> second.active() instanceof EditorTab && second.code().getText().contains("Kasse"));
        second.close();

        TestApp third = TestApp.start(dir, SETTINGS.formatted("false", "true"));
        // Unter Last antwortet auch die eigene Platte manchmal zu spaet; dann kommt der Tab nach und trotzdem nach vorn
        Fx.await("ohne Startseite: der zuletzt aktive Tab", 30, () -> "Kasse.java".equals(third.active().titleProperty().get()));
        Fx.run(() -> assertEquals(shop, third.window.activeSpace()));
        third.close();

        TestApp off = TestApp.start(dir, SETTINGS.formatted("true", "false"));
        Fx.run(() -> assertEquals(List.of("Start"), titles(off), "abgeschaltet"));
        off.close();
    }

    @Test
    void survivesABrokenFile() throws Exception {
        write(temp.toRealPath().resolve("profil/tabs.json"), "{\"tabs\":[{\"path\":null}");
        TestApp app = TestApp.start(temp.toRealPath(), SETTINGS.formatted("true", "true"));
        Fx.run(() -> assertEquals(List.of("Start"), titles(app)));
        app.close();
    }

    /** Wie nach einem Absturz: Der Entwurf liegt noch da, niemand hat gespeichert oder verworfen. */
    @Test
    void unsavedTextSurvivesACrash(@TempDir Path temp) throws Exception {
        Path dir = temp.toRealPath();
        Path kept = Files.writeString(dir.resolve("kept.txt"), "alt");
        Path gone = Files.writeString(dir.resolve("gone.txt"), "weg");
        TestApp first = TestApp.start(dir, SETTINGS.formatted("true", "false"));
        for (Path f : new Path[]{kept, gone}) {
            Fx.run(() -> first.window.openFile(f));
            Fx.await("geladen", 5, () -> first.code() != null && first.code().getLength() == 3);
            Fx.run(() -> first.code().insertText(0, "neu "));
        }
        Path drafts = first.app.dirs.drafts();
        Path copy = Files.createDirectories(dir.resolve("kopie"));
        Fx.await("Entwuerfe geschrieben", 5, () -> first.app.drafts.files().size() == 2);
        for (Path p : list(drafts)) Files.copy(p, copy.resolve(p.getFileName()));
        Fx.run(() -> {
            first.app.commands.run("editor.save");
            first.window.openFile(kept);
            first.app.commands.run("editor.save");
        });
        Fx.await("Gespeichertes braucht keinen Entwurf", 5, () -> first.app.drafts.files().isEmpty());
        first.close();

        for (Path p : list(copy)) Files.copy(p, drafts.resolve(p.getFileName()));
        Files.writeString(kept, "inzwischen geaendert");
        Files.setLastModifiedTime(kept, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5000));
        Files.delete(gone);
        TestApp second = TestApp.start(dir, SETTINGS.formatted("true", "false"));
        Fx.await("beide wieder ungespeichert", 10, () -> second.window.tabs().stream().filter(t -> t.modifiedProperty().get()).count() == 2);
        Fx.run(() -> {
            second.window.openFile(kept);
            assertEquals("neu alt", second.code().getText());
            second.code().undo();
            assertEquals("inzwischen geaendert", second.code().getText(), "rueckgaengig fuehrt zum Stand auf der Platte");
            GimbalTab lost = second.window.tabs().stream().filter(t -> t.titleProperty().get().startsWith("gone")).findFirst().orElseThrow();
            second.window.openTab(lost);
            assertEquals("neu weg", second.code().getText());
            second.app.commands.run("editor.save");
        });
        assertEquals("neu weg", Files.readString(gone), "Speichern legt die fehlende Datei wieder an");
        second.close();
        assertEquals(0, list(drafts).size(), "nach dem Beenden bleibt nichts liegen");
    }

    private static java.util.List<Path> list(Path folder) throws java.io.IOException {
        try (var files = Files.list(folder)) {
            return files.toList();
        }
    }
    /** Nichts wiederherzustellen und ohne Startseite: ein Terminal; ein unsinniger Startordner wird gemeldet. */
    @Test
    void startsWithATerminalAndReportsABadStartFolder() throws Exception {
        Path dir = temp.toRealPath();
        write(dir.resolve("profil/tabs.json"), "{\"tabs\":[{\"path\":\"a\\u0000b\",\"shell\":\"\"}],\"active\":0}");
        TestApp app = TestApp.start(dir, "{\"version\":5,\"lsp\":{\"enabled\":false},\"terminal\":{\"startDirectory\":\"x\\u0000y\"},"
                + "\"window\":{\"openHomeOnStart\":false,\"restoreTabs\":true}}");
        Fx.await("Terminal", 10, () -> app.active() instanceof TerminalTab);
        Fx.await("gemeldet", 10, () -> TestApp.text(app.window.lookup(".toast-layer")).contains("The start folder in the settings is invalid"));
        app.close();
    }
}
