package dev.gimbal;

import dev.gimbal.editor.EditorTab;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Das Fenster der App als Ganzes: Ein zweiter Start holt es nach vorn, Schliessen fragt bei Ungespeichertem und merkt
 * sich die Groesse.
 */
class AppWindowTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;

    @Test
    void secondStartAndClosing() throws Exception {
        Path lock = Files.createDirectories(dir.resolve("sperre"));
        SingleInstance first = SingleInstance.claim(lock, Duration.ofSeconds(1)).orElseThrow();
        SingleInstance.setCurrent(first);
        TestApp app;
        try {
            app = TestApp.start(dir, "{\"version\":6}");
        } finally {
            SingleInstance.setCurrent(null);
        }
        try {
            // Ein zweiter Start mit demselben Profil: das Fenster kommt nach vorn, der zweite endet
            assertTrue(SingleInstance.claim(lock, Duration.ofSeconds(10)).isEmpty());

            // Schliessen mit einer geaenderten Datei: Rueckfrage, abgebrochen bleibt das Fenster offen
            Path f = Files.writeString(dir.resolve("offen.txt"), "a\n");
            Fx.run(() -> app.window.openFile(f));
            Fx.await("offen", 10, () -> app.active() instanceof EditorTab);
            Fx.run(() -> app.code().appendText("geaendert\n"));
            app.answering(() -> app.stage.fireEvent(new WindowEvent(app.stage, WindowEvent.WINDOW_CLOSE_REQUEST)), null, false);
            assertTrue(Fx.get(app.stage::isShowing), "abgebrochen: bleibt offen");
            Fx.run(() -> ((EditorTab) app.active()).save());

            // Ohne Ungespeichertes: Groesse merken
            Fx.run(() -> {
                app.stage.setWidth(1111);
                app.stage.fireEvent(new WindowEvent(app.stage, WindowEvent.WINDOW_CLOSE_REQUEST));
            });
            assertTrue(Fx.get(() -> app.app.prefs().window.width) > 0);
        } finally {
            first.release();
            app.close();
        }
    }
}
