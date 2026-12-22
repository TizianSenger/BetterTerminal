package dev.gimbal;

import dev.gimbal.editor.EditorTab;
import dev.gimbal.lsp.ServerSpec;
import javafx.scene.control.Button;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Der Hinweis ueber dem Editor, wenn ein Sprachserver fehlt oder abstuerzt: installieren, wegklicken, neu starten. */
class SupportBannerTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp app;

    @BeforeAll
    static void start() throws Exception {
        app = TestApp.start(dir, "{\"version\":6,\"lsp\":{\"enabled\":true}}");
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Fx.run(() -> {
            // Fehlt: kein Befehl, nur ein Hinweis zum Installieren
            app.app.lsp.register(ServerSpec.of("fehlt", "Fehlt", Set.of("ini"), root -> Optional.empty()).install("echo installieren").readsOnly());
            // Stuerzt ab: ein Programm, das sofort endet
            app.app.lsp.register(ServerSpec.of("kaputt", "Kaputt", Set.of("batch"), root -> Optional.of(List.of(java, "-version"))).readsOnly());
        });
    }

    @AfterAll
    static void stop() throws Exception {
        app.close();
    }

    private static Optional<Button> button(String text) {
        return app.active().content().lookupAll(".button").stream().filter(b -> b instanceof Button x && text.equals(x.getText()))
                .map(Button.class::cast).findFirst();
    }

    @Test
    void missingServer() throws Exception {
        Path ini = Files.writeString(dir.resolve("a.ini"), "[x]\na=1\n");
        Fx.run(() -> app.window.openFile(ini));
        Fx.await("Hinweis", 20, () -> app.active() instanceof EditorTab && button("Install in terminal").isPresent());
        assertTrue(Fx.get(() -> TestApp.text(app.active().content())).contains("Install with: echo installieren"));
        Fx.run(() -> button("Install in terminal").orElseThrow().fire());
        Fx.await("im Terminal", 20, () -> app.active() instanceof dev.gimbal.terminal.TerminalTab);
        Fx.run(() -> app.window.openFile(ini));
        Fx.await("wieder im Editor", 10, () -> app.active() instanceof EditorTab && button("Install in terminal").isPresent());
        Fx.run(() -> app.active().content().lookupAll(".button").stream()
                .filter(b -> b instanceof Button x && x.getTooltip() != null && "Dismiss".equals(x.getTooltip().getText()))
                .map(Button.class::cast).findFirst().orElseThrow().fire());
        Fx.await("weggeklickt", 5, () -> app.app.prefs().lsp.dismissed.contains("fehlt"));
        app.reset();
        TestApp.assertNoErrors();
    }

    @Test
    void crashedServer() throws Exception {
        Path toml = Files.writeString(dir.resolve("a.bat"), "echo 1\r\n");
        Fx.run(() -> app.window.openFile(toml));
        Fx.await("abgestuerzt", 40, () -> app.active() instanceof EditorTab && button("Restart").isPresent());
        Fx.run(() -> button("Restart").orElseThrow().fire());
        Thread.sleep(500);
        app.reset();
        TestApp.assertNoErrors();
    }
}
