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
        Fx.run(() -> {
            GimbalTab active = third.active();
            assertEquals("Kasse.java", active.titleProperty().get(), "ohne Startseite: der zuletzt aktive Tab");
            assertEquals(shop, third.window.activeSpace());
        });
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
}
