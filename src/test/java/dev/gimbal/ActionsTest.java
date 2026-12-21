package dev.gimbal;

import dev.gimbal.core.AppCommand;
import dev.gimbal.editor.EditorTab;
import dev.gimbal.ext.WorkEvents;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Was man in der echten App tut, steht im Protokoll der Bedienschritte, aber nichts Vertrauliches. */
class ActionsTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;

    @Test
    void recordsWhatTheUserDoes() throws Exception {
        TestApp test = TestApp.start(dir, "{\"lsp\":{\"enabled\":false},\"window\":{\"restoreTabs\":false}}");
        try {
            Path file = Files.writeString(dir.toRealPath().resolve("Notiz.txt"), "geheimer Inhalt");
            Fx.run(() -> {
                test.app.commands.register(new AppCommand("test.boom", "Test command", "fth-x", "", () -> { }));
                test.window.openFile(file);
                test.app.commands.run("test.boom");
                test.app.commands.run("home.open");
                test.window.openFile(file);
                test.app.settings.update(s -> s.editor.fontSize = 17);
                test.app.work.tell(l -> l.finished(new WorkEvents.Finished(WorkEvents.Task.TEST, "mvn test -Dkey=geheim", false, true, 3200, 1, 1, false, () -> { })));
                test.app.work.tell(l -> l.finished(new WorkEvents.Finished(WorkEvents.Task.OTHER, "login geheim", true, true, 900, -1, -1, false, () -> { })));
                test.app.work.tell(WorkEvents.Listener::pushed);
                test.window.closeTab(test.active());
            });
            String log = String.join("\n", test.app.actions.recent());
            for (String expected : new String[]{"started Gimbal", "opened file " + file, "command: Test command", "command: Home",
                    "switched to file " + file, "settings changed: editor.fontSize", "test failed after 3 s",
                    "terminal command succeeded after 1 s", "pushed", "closed file " + file}) {
                assertTrue(log.contains("  " + expected), expected + " fehlt in:\n" + log);
            }
            assertFalse(log.contains("geheim"), "keine Inhalte und keine Befehlszeilen:\n" + log);

            Fx.run(() -> test.app.commands.run("help.actions"));
            Fx.await("Protokoll offen", 10, () -> test.active() instanceof EditorTab e && e.file().equals(test.app.actions.file()));
            Fx.await("mit Inhalt", 10, () -> ((EditorTab) test.active()).text().orElse("").contains("command: Test command"));

            int before = test.app.actions.recent().size();
            Fx.run(() -> {
                test.app.settings.update(s -> s.logs.actions = false);
                test.app.commands.run("test.boom");
            });
            assertEquals(before, test.app.actions.recent().size(), "abgeschaltet: nichts mehr");
        } finally {
            test.close();
        }
    }
}
