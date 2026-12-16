package dev.nox;

import dev.nox.core.Settings;
import dev.nox.editor.EditorTab;
import dev.nox.ext.AppContext;
import dev.nox.home.HomeTab;
import dev.nox.settings.SettingsTab;
import dev.nox.terminal.TerminalTab;
import dev.nox.ui.MainWindow;
import dev.nox.ui.NoxTab;
import dev.nox.viewer.PdfTab;
import javafx.scene.Node;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.fxmisc.richtext.CodeArea;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Startet die echte App mit leerem Profil und benutzt sie. Braucht einen Bildschirm, aber kein Netz. */
class AppTest {
    @TempDir(cleanup = CleanupMode.NEVER) // die Shell haelt den Ordner noch kurz offen
    static Path dir;
    private static TestApp test;
    private static Stage stage;
    private static MainWindow window;
    private static AppContext app;

    @BeforeAll
    static void launch() throws Exception {
        String start = dir.toRealPath().toString().replace("\\", "\\\\");
        test = TestApp.start(dir, "{\"version\":2,\"terminal\":{\"startDirectory\":\"" + start + "\"},\"lsp\":{\"enabled\":false}}");
        stage = test.stage;
        window = test.window;
        app = test.app;
    }

    @AfterAll
    static void close() throws Exception {
        test.close();
    }

    @BeforeEach
    void onlyHome() throws Exception {
        test.reset();
    }

    private static NoxTab active() {
        return test.active();
    }

    private static String text(Node root) {
        return TestApp.text(root);
    }

    private static CodeArea code() {
        return test.code();
    }

    private Path file(String name, String content) throws Exception {
        return Files.writeString(dir.resolve(name), content);
    }

    @Test
    void everySettingsPageOpensAndThemesSwitch() throws Exception {
        Fx.run(() -> app.commands.run("settings.open"));
        for (var page : app.settingsPages) {
            Fx.run(() -> {
                ((SettingsTab) active()).select(page.title());
                stage.getScene().getRoot().applyCss();
                stage.getScene().getRoot().layout();
                assertTrue(text(active().content()).contains(page.title()), page.title());
            });
        }
        for (var theme : List.copyOf(app.themes.all())) {
            Fx.run(() -> {
                app.settings.update(s -> s.appearance.theme = theme.id());
                assertSame(theme, app.themes.current());
            });
        }
    }

    @Test
    void everyWidgetCanBeShownTogether() throws Exception {
        Fx.run(() -> {
            app.settings.update(s -> s.home.tiles = new java.util.ArrayList<>(app.homeWidgets.stream()
                    .map(w -> new Settings.Tile(w.id(), w.width(), w.height())).toList()));
            // Die offene Startseite durch eine mit allen Widgets ersetzen
            NoxTab old = active();
            app.commands.run("settings.open");
            window.closeTab(old);
            app.commands.run("home.open");
        });
        Fx.await("alle Widgets", 5, () -> active().content().lookupAll(".widget").size() == app.homeWidgets.size());
        Fx.run(() -> assertTrue(text(active().content()).contains("Aufgaben")));
    }

    @Test
    void editsSavesAndProtectsFiles() throws Exception {
        Path f = file("a.java", "class A {}\r\n");
        Fx.run(() -> window.openFile(f));
        Fx.await("Datei geladen", 5, () -> code().getLength() > 0);
        Fx.run(() -> {
            code().insertText(0, "// neu\n");
            assertTrue(active().modifiedProperty().get());
            assertTrue(((EditorTab) active()).save());
            assertFalse(active().modifiedProperty().get());
            window.openFile(f);
            assertEquals(1, window.tabs().stream().filter(EditorTab.class::isInstance).count(), "gleiche Datei nur einmal");
        });
        assertEquals("// neu\r\nclass A {}\r\n", Files.readString(f), "Zeilenenden bleiben");

        Files.writeString(f, "von aussen");
        Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5000));
        Fx.run(() -> {
            app.commands.run("home.open");
            window.openFile(f);
        });
        Fx.await("Aenderung von aussen uebernommen", 5, () -> code().getText().equals("von aussen"));
    }

    @Test
    void showsMarkdownPreview() throws Exception {
        Files.createDirectories(dir.resolve("bilder"));
        Path f = file("lies.md", """
                # Titel

                Text mit **fett**, `code` und [Link](a.java).

                - [x] erledigt
                - offen

                | A | B |
                |---|--:|
                | 1 | 2 |

                ```java
                int x = 1;
                ```

                <script>alert("boese")</script>
                ![weg](fehlt.png)
                """);
        Fx.run(() -> window.openFile(f));
        Fx.await("Vorschau", 5, () -> active().content().lookup(".md-table") != null);
        Fx.run(() -> {
            Node preview = active().content().lookup(".markdown");
            String shown = text(preview);
            for (String s : new String[]{"Titel", "fett", "Link", "erledigt", "2", "int", "[Bild: weg]"}) assertTrue(shown.contains(s), s + " fehlt in: " + shown);
            assertFalse(shown.contains("boese"), "Skripte werden nicht angezeigt");
            assertNotNull(preview.lookup(".syn-keyword"), "Code ist eingefaerbt");
            active().content().lookupAll(".mode-button").stream().map(ToggleButton.class::cast)
                    .filter(b -> b.getText().equals("Quelltext")).forEach(b -> b.setSelected(true));
            assertNull(active().content().lookup(".markdown"));
            assertEquals(Settings.MarkdownMode.SOURCE, app.prefs().editor.markdownMode);
            app.settings.update(s -> s.editor.markdownMode = Settings.MarkdownMode.SPLIT);
        });
    }

    @Test
    void opensPdf() throws Exception {
        Path f = dir.resolve("leer.pdf");
        try (PDDocument d = new PDDocument()) {
            for (int i = 0; i < 12; i++) d.addPage(new PDPage());
            d.save(f.toFile());
        }
        Fx.run(() -> window.openFile(f));
        Fx.await("Seiten gezeichnet", 10, () -> active() instanceof PdfTab p && p.status().startsWith("12 Seiten") && !p.status().contains(" 0 gezeichnet"));
        Fx.run(() -> assertFalse(((PdfTab) active()).status().contains("12 gezeichnet"), "nur sichtbare Seiten"));
        Files.writeString(file("kaputt.pdf", "kein PDF"), "kein PDF");
        Fx.run(() -> window.openFile(dir.resolve("kaputt.pdf")));
        Fx.await("Fehlermeldung", 5, () -> text(active().content()).contains("kann nicht gelesen werden"));
    }

    @Test
    void terminalFollowsFolderBothWays() throws Exception {
        Path sub = Files.createDirectories(dir.toRealPath().resolve("unter ordner"));
        Fx.run(() -> window.openTerminal(null, dir.toRealPath()));
        Fx.await("Shell bereit", 20, () -> active() instanceof TerminalTab t && t.isIdle());
        Fx.run(() -> window.navigateTo(sub));
        Fx.await("Ordner gewechselt", 10, () -> sub.equals(window.directoryProperty().get()));
        Fx.run(() -> {
            assertEquals("unter ordner", active().titleProperty().get());
            window.openFile(dir.resolve("gibtsnicht.txt"));
            assertInstanceOf(TerminalTab.class, active(), "fehlende Datei oeffnet keinen Tab");
        });
    }

    @Test
    void showsWhereARunFailed() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(dev.nox.terminal.ShellRegistry.findOnPath(
                dev.nox.terminal.ShellRegistry.isWindows() ? "java.exe" : "java").isPresent());
        Path f = file("Absturz.java", """
                class Absturz {
                    public static void main(String[] args) {
                        System.out.println("los");
                        throw new IllegalStateException("kaputt");
                    }
                }
                """);
        Fx.run(() -> window.openFile(f));
        Fx.await("Datei geladen", 5, () -> code() != null && code().getLength() > 0);
        Fx.run(() -> ((EditorTab) active()).run());
        Fx.await("Fehlerstelle erkannt", 40, () -> app.lastRun.get() != null && !app.lastRun.get().locations().isEmpty());
        Fx.run(() -> {
            var run = app.lastRun.get();
            assertEquals(4, run.locations().get(0).line());
            assertEquals(f.toRealPath(), run.locations().get(0).file().toRealPath());
            assertTrue(run.fromEditor());
            assertEquals(1, run.exitCode());
        });
        Fx.await("Liste ist offen", 5, () -> {
            Node panel = window.lookup(".problems-panel");
            return panel != null && panel.getParent().isVisible() && text(panel).contains("Absturz.java:4");
        });
        Fx.run(() -> app.commands.run("problems.toggle"));
    }

    @Test
    void narrowWindowHidesPanelsAndBringsThemBack() throws Exception {
        Fx.run(() -> {
            app.settings.update(s -> {
                s.files.explorerVisible = true;
                s.files.gitPanelVisible = true;
            });
            stage.setWidth(1400);
        });
        Fx.await("beide Leisten", 5, () -> width(".explorer") && width(".git-panel"));
        Fx.run(() -> stage.setWidth(640));
        Fx.await("hoechstens eine Leiste", 5, () -> !(width(".explorer") && width(".git-panel")));
        Fx.run(() -> stage.setWidth(1400));
        Fx.await("wieder beide", 5, () -> width(".explorer") && width(".git-panel"));
        Fx.run(() -> app.settings.update(s -> s.files.gitPanelVisible = false));
    }

    private static boolean width(String selector) {
        Node n = window.lookup(selector);
        return n != null && n.getParent().isVisible() && n.getParent().getLayoutBounds().getWidth() > 100;
    }

    @Test
    void everyCommandHasUniqueShortcut() {
        List<String> keys = app.commands.all().stream().map(app.commands::shortcutOf).filter(s -> !s.isBlank()).toList();
        assertEquals(keys.size(), keys.stream().distinct().count(), keys.toString());
        keys.forEach(k -> assertTrue(dev.nox.core.CommandRegistry.parse(k).isPresent(), k));
    }
}
