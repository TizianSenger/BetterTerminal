package dev.gimbal;

import java.util.Locale;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Jede Sprache einmal durch die echte Oberflaeche: oeffnen, Fehler sehen, Vorschlag mit Enter uebernehmen. */
class LanguageUiTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp app;

    @BeforeAll
    static void start() throws Exception {
        app = TestApp.start(dir, "{\"version\":3,\"lsp\":{\"trusted\":[\"" + dir.toString().replace("\\", "\\\\") + "\"]}}");
    }

    @AfterAll
    static void stop() throws Exception {
        app.close();
    }

    @AfterEach
    void closeTabs() throws Exception {
        app.reset();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("dev.gimbal.LanguageCase#all")
    void showsErrorsAndAcceptsSuggestion(LanguageCase c) throws Exception {
        Path project = Files.createDirectories(dir.resolve(c.name()));
        c.assumeInstalled(app.app.lsp, project);
        Path file = c.write(project);

        Fx.run(() -> app.window.openFile(file));
        Fx.await("Datei geladen", 10, () -> app.code() != null && app.code().getText().equals(c.text()));
        Fx.await("Farben", 10, () -> !app.active().content().lookupAll(".text").isEmpty()
                && app.code().getStyleSpans(0, app.code().getLength()).stream().anyMatch(s -> !s.getStyle().isEmpty()));

        if (c.error() != null) {
            Fx.await("Meldung „" + c.error() + "“", 90, () -> app.app.lsp.diagnostics().getOrDefault(file, java.util.List.of()).stream()
                    .anyMatch(d -> d.getMessage().getLeft().toLowerCase(Locale.ROOT).contains(c.error())));
            Fx.await("Unterringelung", 90, () -> app.code().getStyleSpans(0, app.code().getLength()).stream()
                    .anyMatch(s -> s.getStyle().contains("diag-error")));
            Fx.await("Zaehler in der Statuszeile", 5, () -> TestApp.text(app.window.lookup(".horizon .editor-status")).contains("error"));
        }
        if (c.completion() == null) return;

        // Analyse kann beim ersten Mal dauern: so lange erneut Strg+Leertaste druecken, bis der Vorschlag da ist.
        long end = System.nanoTime() + 90_000_000_000L;
        while (!Fx.get(() -> selectSuggestion(c.completion()))) {
            assertTrue(System.nanoTime() < end, "Vorschlag " + c.completion() + " erscheint nicht");
            Fx.run(() -> {
                app.code().requestFocus();
                app.code().moveTo(c.caret());
                app.press(KeyCode.SPACE, true);
            });
            Thread.sleep(700);
        }
        Fx.run(() -> app.press(KeyCode.ENTER, false));
        Fx.await("Vorschlag eingesetzt", 10, () -> app.code().getText().startsWith(c.completion(), c.wordStart()));
        Fx.run(() -> assertTrue(app.active().modifiedProperty().get()));
    }

    @org.junit.jupiter.api.Test
    void renamingAJavaFileRenamesTheClass() throws Exception {
        LanguageCase java = LanguageCase.all().filter(c -> "java".equals(c.language())).findFirst().orElseThrow();
        Path project = Files.createDirectories(dir.resolve("Umbenennen"));
        java.assumeInstalled(app.app.lsp, project);
        Path old = Files.writeString(project.resolve("Alt.java"), "class Alt {\n    static int eins() { return 1; }\n}\n");
        Path user = Files.writeString(project.resolve("Nutzer.java"), "class Nutzer {\n    int x = Alt.eins();\n}\n");
        Fx.run(() -> app.window.openFile(old));
        Fx.await("geladen", 10, () -> app.code() != null && app.code().getLength() > 0);
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        Fx.await("Server bereit", 90, () -> app.window.renameClass(old, "Neu", () -> done.set(true)));
        Fx.await("umbenannt", 60, done::get);
        assertTrue(Files.exists(project.resolve("Neu.java")) && !Files.exists(old));
        assertTrue(Files.readString(project.resolve("Neu.java")).startsWith("class Neu"));
        assertTrue(Files.readString(user).contains("Neu.eins()"), Files.readString(user));
    }

    private static boolean selectSuggestion(String text) {
        if (!(app.popup(".completion-list").orElse(null) instanceof ListView<?> list)) return false;
        for (int i = 0; i < list.getItems().size(); i++) {
            if (!list.getItems().get(i).toString().contains("label=" + text)) continue;
            list.getSelectionModel().select(i);
            return true;
        }
        return false;
    }
}
