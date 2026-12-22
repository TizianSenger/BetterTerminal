package dev.gimbal;

import dev.gimbal.core.Settings;
import dev.gimbal.editor.EditorTab;
import dev.gimbal.ext.AppContext;
import dev.gimbal.home.HomeTab;
import dev.gimbal.settings.SettingsTab;
import dev.gimbal.terminal.TerminalTab;
import dev.gimbal.ui.MainWindow;
import dev.gimbal.ui.GimbalTab;
import dev.gimbal.git.DiffTab;
import dev.gimbal.viewer.ImageTab;
import dev.gimbal.viewer.MediaTab;
import dev.gimbal.viewer.PdfTab;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.Node;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.fxmisc.richtext.CodeArea;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
        test = TestApp.start(dir, "{\"version\":3,\"terminal\":{\"startDirectory\":\"" + start + "\"},\"lsp\":{\"enabled\":false}}");
        stage = test.stage;
        window = test.window;
        app = test.app;
    }

    @AfterAll
    static void close() throws Exception {
        test.close();
    }

    @AfterEach
    void noErrors() {
        TestApp.assertNoErrors();
    }

    @BeforeEach
    void onlyHome() throws Exception {
        test.reset();
    }

    private static GimbalTab active() {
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
            GimbalTab old = active();
            app.commands.run("settings.open");
            window.closeTab(old);
            app.commands.run("home.open");
        });
        Fx.await("alle Widgets", 5, () -> active().content().lookupAll(".widget").size() == app.homeWidgets.size());
        Fx.run(() -> assertTrue(text(active().content()).contains("Tasks")));
    }

    private static Settings.Tile tile(String id) {
        return app.prefs().home.tiles.stream().filter(t -> t.id.equals(id)).findFirst().orElseThrow();
    }

    /** Drueckt in der Mitte und zieht um so viele Pixel. */
    private static void drag(Node n, double dx, double dy) {
        var b = n.localToScene(n.getBoundsInLocal());
        double x = b.getCenterX();
        double y = b.getCenterY();
        TestApp.mouse(n, javafx.scene.input.MouseEvent.MOUSE_PRESSED, x, y);
        for (int i = 1; i <= 4; i++) {
            TestApp.mouse(n, javafx.scene.input.MouseEvent.MOUSE_DRAGGED, x + dx * i / 4, y + dy * i / 4);
            stage.getScene().getRoot().layout();
        }
        TestApp.mouse(n, javafx.scene.input.MouseEvent.MOUSE_RELEASED, x + dx, y + dy);
        stage.getScene().getRoot().layout();
    }

    @Test
    void widgetsGoWhereTheyAreDroppedAndStayThere() throws Exception {
        double[] size = {stage.getWidth(), stage.getHeight()};
        Fx.run(() -> {
            stage.setWidth(1400);
            stage.setHeight(900);
            app.settings.update(s -> {
                s.appearance.animations = false; // sonst wird gemessen, waehrend der Explorer noch zugleitet
                s.files.explorerVisible = false;
                s.home.tiles = new java.util.ArrayList<>(List.of(new Settings.Tile("clock", 2, 2, 0, 0), new Settings.Tile("system", 2, 2, 2, 0)));
            });
            GimbalTab old = active();
            app.commands.run("settings.open");
            window.closeTab(old);
            app.commands.run("home.open");
        });
        Fx.await("Startseite steht", 5, () -> active().content().lookup(".dashboard") != null
                && ((javafx.scene.layout.Region) active().content().lookup(".dashboard")).getWidth() > 1200);
        Fx.run(() -> {
            ((HomeTab) active()).setEditing(true);
            stage.getScene().getRoot().layout();
            double column = (((javafx.scene.layout.Region) active().content().lookup(".dashboard")).getWidth() + 10) / 8;
            Node clock = active().content().lookupAll(".widget-handle").stream()
                    .filter(n -> n.getAccessibleText().startsWith("Clock")).findFirst().orElseThrow();
            drag(clock, column * 5, 114);
            assertEquals("5,1", tile("clock").column + "," + (tile("clock").row), "dort, wo es losgelassen wurde");
            assertEquals("2,0", tile("system").column + "," + tile("system").row, "das andere bleibt stehen");
            drag(clock, -column * 3, 0);
            assertEquals("2,0", tile("clock").column + "," + tile("clock").row);
            assertEquals("2,2", tile("system").column + "," + tile("system").row, "macht Platz");
            Node corner = clock.getParent().lookup(".widget-corner");
            drag(corner, column, 114);
            assertEquals("3x3", tile("clock").width + "x" + tile("clock").height);
            assertEquals(3, tile("system").row, "weicht dem groesseren aus");
            clock.fireEvent(key(KeyCode.LEFT));
            assertEquals(1, tile("clock").column, "geht auch mit der Tastatur");
            ((HomeTab) active()).setEditing(false);
        });
        Fx.run(() -> {
            stage.setWidth(600);
        });
        Fx.await("schmal", 5, () -> ((javafx.scene.layout.Region) active().content().lookup(".dashboard")).getWidth() < 560);
        Fx.run(() -> {
            stage.getScene().getRoot().layout();
            assertEquals("1,0,3x3", tile("clock").column + "," + tile("clock").row + "," + tile("clock").width + "x" + tile("clock").height,
                    "ein schmales Fenster aendert nichts Gespeichertes");
            stage.setWidth(size[0]);
            stage.setHeight(size[1]);
            app.settings.update(s -> {
                s.appearance.animations = true;
                s.files.explorerVisible = true;
                s.home.tiles = null;
            });
        });
    }

    @Test
    void notesTypedJustBeforeClosingAreKept() throws Exception {
        Fx.run(() -> {
            app.settings.update(s -> s.home.tiles = new java.util.ArrayList<>(List.of(new Settings.Tile("notes", 2, 2, 0, 0))));
            HomeTab home = new HomeTab(app);
            app.commands.run("settings.open");
            window.tabs().stream().filter(HomeTab.class::isInstance).forEach(window::closeTab);
            window.openTab(home);
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            ((javafx.scene.control.TextArea) home.content().lookup(".plain-area")).setText("schnell noch");
            home.dispose();
            app.settings.update(s -> s.home.tiles = null);
        });
        assertEquals("schnell noch", Files.readString(app.dirs.root().resolve("notes.txt")));
        Fx.run(() -> {
            window.tabs().stream().filter(HomeTab.class::isInstance).forEach(window::closeTab);
            app.commands.run("home.open");
        });
    }

    @Test
    void bottomBarHidesToAStripAndComesBack() throws Exception {
        Fx.run(() -> {
            Node bar = stage.getScene().getRoot().lookup(".horizon");
            Node strip = stage.getScene().getRoot().lookup(".horizon-handle");
            assertTrue(bar.isVisible() && !strip.isVisible());
            ((javafx.scene.control.Button) bar.lookup(".horizon-hide")).fire();
            assertFalse(bar.isVisible() || bar.isManaged());
            assertFalse(app.prefs().window.bottomBar, "wird gemerkt");
            ((javafx.scene.control.Button) strip).fire();
            assertTrue(bar.isVisible() && !strip.isVisible());
        });
    }

    @Test
    void gitPanelHasACloseButtonEvenWithoutRepository() throws Exception {
        Fx.run(() -> {
            app.settings.update(s -> s.files.gitPanelVisible = false);
            app.commands.run("git.panel");
            assertTrue(app.prefs().files.gitPanelVisible);
            Node close = stage.getScene().getRoot().lookup(".git-close");
            assertTrue(close.isVisible() && close.getParent().isVisible());
            ((javafx.scene.control.Button) close).fire();
            assertFalse(app.prefs().files.gitPanelVisible);
        });
    }

    @Test
    void gitPanelAmendsStashesAndBringsBack() throws Exception {
        Path repo = Files.createDirectories(dir.resolve("panel-repo"));
        Path f = repo.resolve("a.txt");
        Files.writeString(f, "eins\n");
        for (String[] c : new String[][]{{"init", "-q"}, {"config", "user.name", "Test"}, {"config", "user.email", "test@example.invalid"},
            {"config", "commit.gpgsign", "false"}, {"add", "-A"}, {"commit", "-qm", "Erster"}}) {
            List<String> command = new ArrayList<>(List.of("git"));
            command.addAll(List.of(c));
            assertEquals(0, new ProcessBuilder(command).directory(repo.toFile()).start().waitFor());
        }
        Files.writeString(f, "zwei\n");
        Fx.run(() -> {
            app.settings.update(s -> s.files.gitPanelVisible = true);
            window.openFile(f);
        });
        Node panel = Fx.get(() -> stage.getScene().getRoot().lookup(".git-panel"));
        Fx.await("Aenderung im Panel", 10, () -> TestApp.text(panel).contains("Unstaged") && TestApp.text(panel).contains("Erster"));
        Fx.run(() -> ((javafx.scene.control.CheckBox) panel.lookup(".check-box")).fire());
        javafx.scene.control.TextArea message = Fx.get(() -> (javafx.scene.control.TextArea) panel.lookup(".text-area"));
        Fx.await("alte Nachricht", 5, () -> "Erster".equals(message.getText()));
        Fx.run(() -> {
            message.setText("Besser");
            ((javafx.scene.control.Button) panel.lookup(".commit-box .primary")).fire();
        });
        Fx.await("ersetzt", 10, () -> TestApp.text(panel).contains("Besser") && !TestApp.text(panel).contains("Erster")
                && message.getText().isEmpty());
        Fx.run(() -> app.commands.run("git.stash"));
        Fx.await("beiseite, Editor zeigt den alten Stand", 10, () -> TestApp.text(panel).contains("Stashed") && "eins\n".equals(code().getText()));
        Fx.run(() -> {
            Node button = panel.lookupAll(".row-action").stream().filter(b -> "Bring back".equals(b.getAccessibleText())).findFirst().orElseThrow();
            ((javafx.scene.control.Button) button).fire();
        });
        Fx.await("wieder da", 10, () -> !TestApp.text(panel).contains("Stashed") && "zwei\n".equals(code().getText()));
        Fx.run(() -> app.settings.update(s -> s.files.gitPanelVisible = false));
    }

    private static void keys(String keys) {
        var matcher = java.util.regex.Pattern.compile("<[A-Za-z-]+>|.").matcher(keys);
        for (String k : matcher.results().map(java.util.regex.MatchResult::group).toList()) {
            KeyCode code = switch (k) {
                case "<Esc>" -> KeyCode.ESCAPE;
                case "<CR>" -> KeyCode.ENTER;
                case "<C-d>" -> KeyCode.D;
                case "<C-r>" -> KeyCode.R;
                default -> null;
            };
            if (code == null) {
                code().fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_TYPED, k, "", KeyCode.UNDEFINED, false, false, false, false));
            } else {
                code().fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", code, false, k.startsWith("<C-"), false, false));
            }
        }
    }

    @Test
    void vimModeWorksInTheEditorAndCanBeSwitchedOff() throws Exception {
        Path f = file("vim.txt", "eins zwei\ndrei\nvier\n");
        Fx.run(() -> window.openFile(f));
        Fx.await("geladen", 5, () -> code().getLength() > 0);
        javafx.scene.control.Button badge = Fx.get(() -> (javafx.scene.control.Button) window.lookup(".vim-badge"));
        Fx.run(() -> {
            stage.requestFocus();
            code().requestFocus();
            assertFalse(badge.isVisible(), "wer Vim nie benutzt hat, sieht unten nichts davon");
            app.commands.run("view.vim");
            assertTrue(badge.isVisible());
            assertEquals("VIM · NORMAL", badge.getText());
        });
        // Fokus in der Szene genuegt; den Windows-Fokus bekommt das Testfenster nicht, solange jemand anderes arbeitet
        Fx.await("Fokus", 5, () -> code().getScene().getFocusOwner() == code());
        Fx.run(() -> {
            keys("dw");
            assertEquals("zwei\ndrei\nvier\n", code().getText());
            keys("i");
            assertEquals("VIM · INSERT", badge.getText());
            code().replaceSelection("neu "); // tippt sonst RichTextFX selbst
            keys("<Esc>");
            assertEquals("neu zwei\ndrei\nvier\n", code().getText());
            keys("jddp");
            assertEquals("neu zwei\nvier\ndrei\n", code().getText());
            keys("uu");
            assertEquals("neu zwei\ndrei\nvier\n", code().getText());
            keys("<C-r>");
            assertEquals("neu zwei\nvier\n", code().getText());
            keys("ggVG");
            assertEquals("VIM · V-LINE", badge.getText());
            keys("<Esc><C-d>"); // nicht "Zeile verdoppeln"
            assertEquals("neu zwei\nvier\n", code().getText());
            keys(":%s/e/E/g<CR>:w<CR>");
            assertFalse(active().modifiedProperty().get());
        });
        assertEquals("nEu zwEi\nviEr\n", Files.readString(f));
        Fx.run(() -> {
            keys("dd:q!<CR>");
        });
        Fx.await("ohne Rueckfrage zu", 5, () -> window.tabs().stream().noneMatch(EditorTab.class::isInstance));
        assertEquals("nEu zwEi\nviEr\n", Files.readString(f));
        Fx.run(() -> {
            badge.fire();
            assertEquals("VIM off", badge.getText());
            assertTrue(badge.isVisible(), "einmal benutzt, bleibt der Schalter unten");
            assertFalse(app.prefs().editor.vim);
        });
    }

    @Test
    void crashedShellKeepsItsOutput() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(dev.gimbal.terminal.ShellRegistry.isWindows());
        var broken = new dev.gimbal.terminal.ShellProfile("kaputt", "Broken", "fth-box", dev.gimbal.terminal.ShellProfile.Kind.OTHER,
                List.of("cmd.exe", "/c", "echo letzte-worte & exit 7"), java.util.Map.of());
        Fx.run(() -> window.openTerminal(broken, dir.toRealPath()));
        Fx.await("Hinweis statt leerem Platz", 15, () -> window.lookup(".terminal-ended") != null
                && TestApp.text(window.lookup(".terminal-ended")).contains("ended with code 7"));
        Fx.run(() -> ((dev.gimbal.terminal.TerminalTab) active()).view().selectAll());
        assertTrue(Fx.get(() -> ((dev.gimbal.terminal.TerminalTab) active()).view().selectedText()).contains("letzte-worte"));
        Fx.run(() -> {
            assertNotNull(((dev.gimbal.terminal.TerminalTab) active()).view().getInputMethodRequests().getTextLocation(0));
            window.closeTab(active());
            assertNull(window.lookup(".terminal-ended"));
        });
    }

    /** Zwei Einfuegungen an derselben Stelle, wie zwei neue Importe vom Sprachserver: in der Reihenfolge, in der sie kommen. */
    @Test
    void insertsAtTheSameSpotInTheGivenOrder() throws Exception {
        Path f = file("Importe.java", "package a;\n\nclass X {}\n");
        Fx.run(() -> window.openFile(f));
        Fx.await("geladen", 5, () -> code().getLength() > 0);
        Fx.run(() -> {
            var at = new org.eclipse.lsp4j.Range(new org.eclipse.lsp4j.Position(1, 0), new org.eclipse.lsp4j.Position(1, 0));
            ((EditorTab) active()).change(dev.gimbal.lsp.TextEdits.replacements(code().getText(), java.util.List.of(
                    new org.eclipse.lsp4j.TextEdit(at, "import a.B;\n"), new org.eclipse.lsp4j.TextEdit(at, "import a.C;\n"))));
            assertEquals("package a;\nimport a.B;\nimport a.C;\n\nclass X {}\n", code().getText());
            code().undo();
            assertEquals("package a;\n\nclass X {}\n", code().getText(), "einmal Rueckgaengig nimmt alles zurueck");
        });
    }

    @Test
    void foldsCommentsAndDuplicates() throws Exception {
        Path f = file("seite.html", "<ul>\n  <li>a</li>\n  <li>b</li>\n</ul>\n<p>x</p>\n");
        Fx.run(() -> window.openFile(f));
        Fx.await("geladen", 5, () -> code().getLength() > 0);
        String original = Files.readString(f);
        double open = Fx.get(() -> code().getTotalHeightEstimate());
        Fx.run(() -> app.commands.run("editor.fold"));
        Fx.await("Zeilen wirklich weg", 5, () -> code().getTotalHeightEstimate() < open * 0.85);
        Fx.run(() -> {
            assertTrue(code().isFolded(1) && code().isFolded(2) && !code().isFolded(3));
            code().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.DOWN, false, false, false, false));
            assertEquals(3, code().getCurrentParagraph(), "Pfeil nach unten springt ueber Eingeklapptes");
            assertEquals(original, code().getText());
            ((EditorTab) active()).goToLine(2);
            assertFalse(code().isFolded(1), "ein Sprung hinein klappt auf");
            app.commands.run("editor.foldAll");
            assertTrue(code().isFolded(1));
            app.commands.run("editor.unfoldAll");
            assertFalse(code().isFolded(1));

            code().moveTo(1, 4);
            app.commands.run("editor.comment");
            assertEquals("  <!-- <li>a</li> -->", code().getText(1));
            app.commands.run("editor.comment");
            assertEquals(original, code().getText());
            code().selectRange(1, 2, 1, 5);
            app.commands.run("editor.duplicate");
            assertEquals("  <li<li>a</li>", code().getText(1));
            code().undo();
            code().replaceText(original);
        });
    }

    @Test
    void debugsAJavaFileInTheEditor() throws Exception {
        Path f = file("Debugg.java", """
                public class Debugg {
                    public static void main(String[] args) {
                        int summe = 0;
                        for (int i = 1; i <= 3; i++) {
                            summe += i;
                        }
                        System.out.println("summe " + summe);
                    }
                }
                """);
        // Einer ist schon von frueher da, bevor die Datei aufgeht
        Fx.run(() -> {
            app.breakpoints.toggle(f, 3);
            window.openFile(f);
        });
        Fx.await("geladen", 5, () -> code().getLength() > 0);
        Fx.run(() -> {
            assertEquals(java.util.Set.of(3), app.breakpoints.of(f), "Laden verschiebt nichts");
            assertTrue(window.lookup(".run-bar").isVisible());
            ((EditorTab) active()).goToLine(5);
            app.commands.run("debug.breakpoint");
            app.breakpoints.toggle(f, 3);
            code().insertText(0, "// neu\n");
            assertEquals(java.util.Set.of(6), app.breakpoints.of(f), "Tippen schon");
            code().undo();
            assertEquals(java.util.Set.of(5), app.breakpoints.of(f));
        });
        Fx.await("roter Punkt", 5, () -> code().lookupAll(".breakpoint.set").size() == 1);
        Fx.run(() -> app.commands.run("debug.start"));
        Fx.await("angehalten", 40, () -> app.debug.paused() && active() instanceof EditorTab && app.debug.locationProperty().get() != null);
        Fx.run(() -> {
            assertEquals(5, app.debug.locationProperty().get().line());
            assertTrue(code().getParagraph(4).getParagraphStyle().contains("execution-line"));
        });
        Fx.await("Variablen in der Leiste", 10, () -> TestApp.text(window.lookup(".debug-panel")).contains("summe"));
        assertEquals("summe = 0", app.debug.evaluate("summe").get(10, java.util.concurrent.TimeUnit.SECONDS).orElseThrow());
        Fx.run(() -> app.commands.run("file.run")); // F5 laeuft weiter bis zur naechsten Runde
        Fx.await("naechste Runde", 10, () -> pausedWith("summe = 1"));
        Fx.run(() -> app.commands.run("debug.over"));
        Fx.await("ein Schritt", 10, () -> app.debug.paused() && app.debug.locationProperty().get() != null && app.debug.locationProperty().get().line() == 4);
        Fx.run(() -> {
            app.commands.run("debug.clear");
            app.commands.run("debug.continue");
        });
        Fx.await("zu Ende", 20, () -> !app.debug.active());
        Fx.run(() -> {
            assertNull(app.debug.locationProperty().get());
            window.openFile(f);
            assertFalse(code().getParagraph(3).getParagraphStyle().contains("execution-line"));
        });
        Fx.await("Ausgabe im Terminal", 10, () -> window.tabs().stream().filter(dev.gimbal.terminal.TerminalTab.class::isInstance)
                .map(dev.gimbal.terminal.TerminalTab.class::cast).anyMatch(t -> {
                    t.view().selectAll();
                    return t.view().selectedText().contains("summe 6");
                }));
    }

    @Test
    void debugsAPythonFileInTheEditor() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(dev.gimbal.core.Bundle.resolve("debug", "debugpy").isPresent(), "debugpy fehlt");
        Path f = file("rechnen.py", """
                summe = 0
                for i in range(1, 4):
                    summe += i
                print("summe", summe)
                """);
        Fx.run(() -> window.openFile(f));
        Fx.await("geladen", 5, () -> code().getLength() > 0);
        Fx.run(() -> {
            assertTrue(window.lookup(".run-bar").lookup(".button") != null);
            ((EditorTab) active()).goToLine(3);
            app.commands.run("debug.breakpoint");
        });
        Fx.await("roter Punkt", 5, () -> code().lookupAll(".breakpoint.set").size() == 1);
        Fx.run(() -> app.commands.run("debug.start"));
        Fx.await("angehalten", 60, () -> app.debug.paused() && active() instanceof EditorTab && app.debug.locationProperty().get() != null);
        Fx.run(() -> {
            assertEquals(3, app.debug.locationProperty().get().line());
            assertTrue(code().getParagraph(2).getParagraphStyle().contains("execution-line"));
        });
        Fx.await("Variablen in der Leiste", 10, () -> TestApp.text(window.lookup(".debug-panel")).contains("summe"));
        assertEquals("summe = 0", app.debug.evaluate("summe").get(10, java.util.concurrent.TimeUnit.SECONDS).orElseThrow());
        Fx.run(() -> app.commands.run("debug.continue"));
        Fx.await("naechste Runde", 10, () -> pausedWith("summe = 1"));
        Fx.run(() -> {
            app.commands.run("debug.clear");
            app.commands.run("debug.continue");
        });
        Fx.await("zu Ende", 20, () -> !app.debug.active());
        Fx.await("Ausgabe im Terminal", 10, () -> window.tabs().stream().filter(dev.gimbal.terminal.TerminalTab.class::isInstance)
                .map(dev.gimbal.terminal.TerminalTab.class::cast).anyMatch(t -> {
                    t.view().selectAll();
                    return t.view().selectedText().contains("summe 6");
                }));
    }

    @Test
    void runsASingleTestFromTheEditor() throws Exception {
        try {
            dev.gimbal.terminal.Installed.python(dir);
        } catch (java.io.IOException e) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "kein Python: " + e.getMessage());
        }
        Path f = file("test_rechnen.py", """
                import unittest

                class RechnerTest(unittest.TestCase):
                    def test_eins(self):
                        print("lief " + "eins")

                    def test_zwei(self):
                        print("lief " + "zwei")
                """);
        Fx.run(() -> window.openFile(f));
        Fx.await("Knoepfe neben den Tests", 10, () -> code().lookupAll(".test-run").stream()
                .filter(n -> !((javafx.scene.control.Label) n).getText().isEmpty()).count() == 3);
        Fx.run(() -> {
            ((EditorTab) active()).goToLine(9);
            app.commands.run("run.testHere");
        });
        Fx.await("nur der eine Test lief", 30, () -> window.tabs().stream().filter(dev.gimbal.terminal.TerminalTab.class::isInstance)
                .map(dev.gimbal.terminal.TerminalTab.class::cast).filter(t -> t.view().session() != null).anyMatch(t -> {
                    t.view().selectAll();
                    String out = t.view().selectedText();
                    return out.contains("lief zwei") && out.contains("Ran 1 test") && !out.contains("lief eins");
                }));
    }

    private static boolean pausedWith(String value) {
        try {
            return app.debug.paused() && value.equals(app.debug.evaluate("summe").get(2, java.util.concurrent.TimeUnit.SECONDS).orElse(""));
        } catch (Exception e) {
            return false;
        }
    }

    @Test
    void everyOpenedFileGetsItsOwnTab() throws Exception {
        Path py = file("skript.py", "print('x')\n");
        Path md = file("notiz.md", "# x\n");
        Fx.run(() -> {
            window.openFile(py);
            window.openFile(md);
            window.openFile(py); // schon offen: kein zweiter Tab
        });
        Fx.await("zwei Datei-Tabs", 5, () -> TestApp.text(stage.getScene().getRoot().lookup(".tab-strip")).contains("skript.py")
                && TestApp.text(stage.getScene().getRoot().lookup(".tab-strip")).contains("notiz.md"));
        Fx.run(() -> assertEquals(3, stage.getScene().getRoot().lookupAll(".tab").size(), "Start und zwei Dateien"));
    }

    @Test
    void editsSavesAndProtectsFiles() throws Exception {
        Path f = file("a.java", "class A {}\r\n");
        Fx.run(() -> window.openFile(f));
        Fx.await("Datei geladen", 5, () -> code().getLength() > 0);
        Fx.run(() -> {
            code().insertText(0, "// neu\n");
            assertTrue(active().modifiedProperty().get());
            Node dot = stage.getScene().getRoot().lookup(".tab.modified .tab-dot");
            assertNotNull(dot, "gefuellter Punkt fuer Ungespeichertes");
            stage.getScene().getRoot().applyCss();
            assertTrue(dot.isVisible());
            assertTrue(((EditorTab) active()).save());
            assertFalse(active().modifiedProperty().get());
            stage.getScene().getRoot().applyCss();
            assertFalse(dot.isVisible(), "nach dem Speichern wieder das Kreuz");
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
    void typedTextSurvivesAChangeFromOutside() throws Exception {
        Path f = file("streit.txt", "alt");
        Fx.run(() -> window.openFile(f));
        Fx.await("geladen", 5, () -> "alt".equals(code().getText()));
        Files.writeString(f, "von aussen, laenger");
        Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5000));
        Fx.run(() -> {
            app.commands.run("home.open");
            window.openFile(f); // laedt jetzt im Hintergrund nach ...
            code().insertText(0, "getippt "); // ... und gleichzeitig tippt jemand
        });
        Thread.sleep(700);
        Fx.run(() -> {
            assertEquals("getippt alt", code().getText());
            code().replaceText("alt"); // wieder unveraendert, damit der Tab ohne Rueckfrage schliesst
        });
    }

    @Test
    void openFileFollowsChangesMadeByGit() throws Exception {
        Path f = file("zweig.txt", "main");
        Fx.run(() -> window.openFile(f));
        Fx.await("geladen", 5, () -> "main".equals(code().getText()));
        Files.writeString(f, "anderer Branch");
        Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5000));
        Fx.run(window::refreshShown);
        Fx.await("neuer Stand ohne Tab-Wechsel", 5, () -> "anderer Branch".equals(code().getText()));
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
            for (String s : new String[]{"Titel", "fett", "Link", "erledigt", "2", "int", "[Image: weg]"}) assertTrue(shown.contains(s), s + " fehlt in: " + shown);
            assertFalse(shown.contains("boese"), "Skripte werden nicht angezeigt");
            assertNotNull(preview.lookup(".syn-keyword"), "Code ist eingefaerbt");
            active().content().lookupAll(".mode-button").stream().map(ToggleButton.class::cast)
                    .filter(b -> "Source".equals(b.getText())).forEach(b -> b.setSelected(true));
            assertNull(active().content().lookup(".markdown"));
            assertEquals(Settings.MarkdownMode.SOURCE, app.prefs().editor.markdownMode);
            app.settings.update(s -> s.editor.markdownMode = Settings.MarkdownMode.SPLIT);
        });
    }

    @Test
    void markdownShowsAlertsYamlAndWholeTables() throws Exception {
        Path f = file("tabelle.md", """
                ---
                title: Probe
                ---
                > [!WARNING]
                > Vorsicht

                > Nur ein Zitat

                | Kurz | Lang |
                |---|---|
                | Donaudampfschiff | %s |
                """.formatted("viel Text ".repeat(60)));
        Fx.run(() -> window.openFile(f));
        Fx.await("Vorschau", 5, () -> active().content().lookup(".md-table") != null);
        Fx.run(() -> {
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            Node preview = active().content().lookup(".markdown");
            assertEquals(1, preview.lookupAll(".md-warning").size());
            assertEquals(2, preview.lookupAll(".md-quote").size());
            String shown = text(preview);
            assertTrue(shown.contains("Warning") && shown.contains("title") && !shown.contains("[!WARNING]"), shown);
            javafx.scene.layout.Region table = (javafx.scene.layout.Region) preview.lookup(".md-table");
            assertTrue(table.getWidth() <= ((javafx.scene.layout.Region) preview).getWidth(), "Tabelle passt auf die Seite");
            var cells = List.copyOf(table.getChildrenUnmodifiable());
            double line = ((javafx.scene.layout.Region) cells.get(0)).getHeight();
            double word = ((javafx.scene.layout.Region) cells.get(2)).getChildrenUnmodifiable().get(0).prefHeight(
                    ((javafx.scene.layout.Region) cells.get(2)).getWidth() - 24);
            assertTrue(word < line * 1.2, "das lange Wort steht in einer Zeile");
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
        Fx.await("Seiten gezeichnet", 10, () -> active() instanceof PdfTab p && p.status().startsWith("12 pages") && !p.status().contains(" 0 rendered"));
        Fx.run(() -> assertFalse(((PdfTab) active()).status().contains("12 rendered"), "nur sichtbare Seiten"));
        Files.writeString(file("kaputt.pdf", "kein PDF"), "kein PDF");
        Fx.run(() -> window.openFile(dir.resolve("kaputt.pdf")));
        Fx.await("Fehlermeldung", 5, () -> text(active().content()).contains("Can't read the PDF"));
    }

    private static void pdfWithPages(Path f, int pages) throws Exception {
        try (PDDocument d = new PDDocument()) {
            for (int i = 0; i < pages; i++) d.addPage(new PDPage());
            d.save(f.toFile());
        }
    }

    /** Was die Leiste unten gerade ueber Gimbals eigene Arbeit sagt. */
    private String activity() {
        Node n = stage.getScene().lookup(".horizon-activity");
        return n instanceof javafx.scene.control.Button b && b.isVisible() ? b.getText() : "";
    }

    /** Neue Fassung mit spaeterer Uhrzeit, damit die Aenderung auch bei grober Zeitaufloesung auffaellt. */
    private static void touchLater(Path f) throws Exception {
        Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 60_000));
    }

    @Test
    void viewersReloadWhenTheFileChangesAndSayIt() throws Exception {
        Path pdf = dir.resolve("bericht.pdf");
        pdfWithPages(pdf, 2);
        Fx.run(() -> window.openFile(pdf));
        Fx.await("zwei Seiten", 10, () -> active() instanceof PdfTab p && p.status().startsWith("2 pages"));
        Thread.sleep(400); // der erste Stand der Datei ist im Hintergrund gemerkt
        pdfWithPages(pdf, 3);
        touchLater(pdf);
        Fx.run(window::refreshShown);
        Fx.await("neu geladen", 10, () -> active() instanceof PdfTab p && p.status().startsWith("3 pages"));
        Fx.await("in der Leiste", 5, () -> activity().equals("Reloaded bericht.pdf, it changed on disk"));
        // Halb geschrieben: Die alte Fassung bleibt stehen
        Files.writeString(pdf, "%PDF-1.4 kaputt");
        touchLater(pdf);
        Fx.run(window::refreshShown);
        Fx.await("Meldung", 10, () -> activity().startsWith("Couldn't reload bericht.pdf"));
        Fx.run(() -> assertTrue(((PdfTab) active()).status().startsWith("3 pages"), "alte Fassung bleibt"));

        Path png = dir.resolve("plot.png");
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(40, 30, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", png.toFile());
        Fx.run(() -> window.openFile(png));
        Fx.await("Bild offen", 5, () -> active() instanceof ImageTab && text(active().content()).contains("40 × 30"));
        Thread.sleep(400);
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(50, 30, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", png.toFile());
        touchLater(png);
        Fx.run(window::refreshShown);
        Fx.await("Bild neu", 10, () -> text(active().content()).contains("50 × 30"));
        Fx.await("in der Leiste", 5, () -> activity().equals("Reloaded plot.png, it changed on disk"));
    }

    @Test
    void svgShowsAsPictureAndCanBeEditedAsText() throws Exception {
        Path svg = file("logo.svg", "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"20\" height=\"10\"><rect width=\"20\" height=\"10\" fill=\"#0a0\"/></svg>");
        Fx.run(() -> window.openFile(svg));
        Fx.await("als Bild", 10, () -> active() instanceof ImageTab && text(active().content()).contains("1024 × 512"));
        Fx.run(() -> {
            javafx.scene.control.Button edit = (javafx.scene.control.Button) active().content().lookupAll(".button").stream()
                    .filter(b -> b instanceof javafx.scene.control.Button x && "Edit as text".equals(x.getText())).findFirst().orElseThrow();
            assertTrue(edit.isVisible());
            edit.fire();
        });
        Fx.await("als Text", 10, () -> active() instanceof EditorTab && code().getText().contains("<rect"));
        Fx.run(() -> assertEquals(1, window.tabs().stream().filter(t -> t.key().equals(dev.gimbal.ui.FileTab.keyOf(svg))).count()));
    }

    /** Muss public sein, damit JNA sie laden kann. */
    public interface Dwm extends com.sun.jna.Library {
        int DwmGetWindowAttribute(com.sun.jna.platform.win32.WinDef.HWND hwnd, int attribute, com.sun.jna.ptr.IntByReference value, int size);
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS)
    void dialogsHaveADarkTitleBar() throws Exception {
        String title = "Probe " + System.nanoTime();
        javafx.application.Platform.runLater(() -> window.confirm(title, "?", "OK"));
        var dwm = com.sun.jna.Native.load("dwmapi", Dwm.class);
        Fx.await("dunkle Titelleiste", 5, () -> {
            var hwnd = com.sun.jna.platform.win32.User32.INSTANCE.FindWindow(null, title);
            var dark = new com.sun.jna.ptr.IntByReference();
            return hwnd != null && dwm.DwmGetWindowAttribute(hwnd, 20, dark, 4) == 0 && dark.getValue() == 1;
        });
        Fx.run(() -> javafx.stage.Window.getWindows().stream().filter(w -> w.getScene() != null && w.getScene().getRoot() instanceof javafx.scene.control.DialogPane)
                .toList().forEach(javafx.stage.Window::hide));
    }

    @Test
    void showsImagesAndStepsThroughFolder() throws Exception {
        Path bilder = Files.createDirectories(dir.resolve("bilder"));
        for (String name : new String[]{"a.png", "b.png"}) {
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(40, 30, java.awt.image.BufferedImage.TYPE_INT_RGB);
            javax.imageio.ImageIO.write(img, "png", bilder.resolve(name).toFile());
        }
        Fx.run(() -> window.openFile(bilder.resolve("a.png")));
        Fx.await("Bild offen", 5, () -> active() instanceof ImageTab && text(active().content()).contains("40 × 30"));
        Fx.run(() -> {
            Node content = active().content();
            for (KeyCode k : new KeyCode[]{KeyCode.PLUS, KeyCode.MINUS, KeyCode.R, KeyCode.DIGIT0, KeyCode.RIGHT}) {
                Event.fireEvent(stage.getScene().getFocusOwner() != null ? stage.getScene().getFocusOwner() : content, key(k));
            }
            // Zweimal "T": Der Streifen geht zu und wieder auf
            // "Convert" oeffnet einen Dialog und wartet auf eine Antwort, siehe ConvertDialogTest
            content.lookupAll(".button").stream().map(javafx.scene.control.ButtonBase.class::cast).filter(b -> !"Convert".equals(b.getText()))
                    .forEach(javafx.scene.control.ButtonBase::fire);
        });
        Fx.run(() -> window.openFile(bilder.resolve("a.png")));
        Fx.run(() -> {
            // Zu oder auf, je nachdem, was die Knoepfe oben hinterlassen haben
            if (!active().content().lookup(".filmstrip").isVisible()) Event.fireEvent(stage.getScene().getFocusOwner(), key(KeyCode.T));
        });
        Fx.await("Streifen mit beiden Bildern", 10, () -> active().content().lookup(".filmstrip") instanceof javafx.scene.control.ListView<?> l && l.isVisible() && l.getItems().size() == 2);
        Fx.run(() -> {
            javafx.scene.control.ListView<?> l = (javafx.scene.control.ListView<?>) active().content().lookup(".filmstrip");
            l.getSelectionModel().select(l.getSelectionModel().getSelectedIndex() == 0 ? 1 : 0);
            assertTrue(((ImageTab) active()).file().getFileName().toString().equals(l.getSelectionModel().getSelectedItem().toString().replaceAll(".*[\\\\/]", "")));
        });
        Path kaputt = Files.writeString(Files.createDirectories(dir.resolve("kaputt")).resolve("kaputt.png"), "kein Bild");
        Fx.run(() -> window.openFile(kaputt));
        Fx.await("Fehlermeldung", 5, () -> text(active().content()).contains("Can't read image"));
    }

    @Test
    void playsAudioAndRejectsBrokenMedia() throws Exception {
        Path wav = dir.resolve("ton.wav");
        byte[] samples = new byte[8000];
        for (int i = 0; i < samples.length; i++) samples[i] = (byte) (Math.sin(i / 4.0) * 60);
        javax.sound.sampled.AudioFormat format = new javax.sound.sampled.AudioFormat(8000, 8, 1, true, false);
        javax.sound.sampled.AudioSystem.write(new javax.sound.sampled.AudioInputStream(new java.io.ByteArrayInputStream(samples), format, samples.length),
                javax.sound.sampled.AudioFileFormat.Type.WAVE, wav.toFile());
        Fx.run(() -> window.openFile(wav));
        Fx.await("Ton geladen", 10, () -> active() instanceof MediaTab m && !"UNKNOWN".equals(m.status()));
        Fx.run(() -> {
            Node content = active().content();
            for (KeyCode k : new KeyCode[]{KeyCode.SPACE, KeyCode.RIGHT, KeyCode.LEFT, KeyCode.SPACE}) Event.fireEvent(content, key(k));
        });
        Files.writeString(dir.resolve("kaputt.mp4"), "kein Video");
        Fx.run(() -> window.openFile(dir.resolve("kaputt.mp4")));
        Fx.await("Fehlermeldung", 10, () -> text(active().content()).contains("can't be played"));
    }

    @Test
    void colorsDiffLines() throws Exception {
        Fx.run(() -> app.workspace().openTab(new DiffTab(app, "demo (diff)", "demo", dir,
                () -> "diff --git a/x b/x\n--- a/x\n+++ b/x\n@@ -1,2 +1,2 @@\n-alt\n+neu\n kontext\n")));
        Fx.await("Diff gezeigt", 5, () -> active() instanceof DiffTab && text(active().content()).contains("+neu"));
        Fx.run(() -> ((javafx.scene.control.ToggleButton) active().content().lookupAll(".mode-button").stream()
                .filter(n -> "Side by side".equals(((javafx.scene.control.ToggleButton) n).getText())).findFirst().orElseThrow()).fire());
        Fx.await("nebeneinander", 5, () -> active().content().lookupAll(".diff-area").size() == 2);
        Fx.run(() -> {
            var sides = active().content().lookupAll(".diff-area").stream().map(n -> ((org.fxmisc.richtext.CodeArea) n).getText()).toList();
            assertTrue(sides.get(0).endsWith("alt\nkontext") && sides.get(1).endsWith("neu\nkontext"), sides.toString());
            app.settings.update(s -> s.git.sideBySide = false);
        });
        Fx.run(() -> app.workspace().openTab(new DiffTab(app, "leer", "leer", dir, () -> "")));
        Fx.await("leerer Diff", 5, () -> text(active().content()).contains("No differences."));
    }

    private static KeyEvent key(KeyCode code) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false);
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
        org.junit.jupiter.api.Assumptions.assumeTrue(dev.gimbal.terminal.ShellRegistry.findOnPath(
                dev.gimbal.terminal.ShellRegistry.isWindows() ? "java.exe" : "java").isPresent());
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
    void explorerPathShowsTheCurrentFolder() throws Exception {
        Path deep = Files.createDirectories(dir.toRealPath().resolve("ein-langer-ordner/noch-ein-langer-ordner/ziel"));
        Fx.run(() -> {
            app.settings.update(s -> s.files.explorerVisible = true);
            window.navigateTo(deep);
        });
        Fx.await("aktueller Ordner in der Pfadleiste sichtbar", 5, AppTest::lastCrumbVisible);
        Fx.run(() -> app.commands.run("search.project"));
        Thread.sleep(200);
        Fx.run(() -> app.commands.run("explorer.toggle"));
        Fx.await("auch nach der Suche", 5, AppTest::lastCrumbVisible);
        Thread.sleep(300);
        Fx.run(() -> assertTrue(lastCrumbVisible(), "und es bleibt so"));
    }

    private static boolean lastCrumbVisible() {
        Node bar = window.lookup(".crumb-scroll");
        return bar != null && bar.lookupAll(".button").stream().anyMatch(n -> "ziel".equals(((javafx.scene.control.Labeled) n).getText())
                && n.localToScene(n.getLayoutBounds()).getMaxX() <= bar.localToScene(bar.getLayoutBounds()).getMaxX() + 1
                && n.localToScene(n.getLayoutBounds()).getMinX() >= bar.localToScene(bar.getLayoutBounds()).getMinX());
    }

    @Test
    void narrowWindowHidesPanelsAndBringsThemBack() throws Exception {
        // Ohne Repository tritt das Git-Panel zur Seite; hier geht es um die Breite, also in einem Repository
        Path repo = Files.createDirectories(dir.resolve("breit"));
        Files.createDirectories(repo.resolve(".git"));
        Path loose = Files.createDirectories(dir.resolve("ohne-repo"));
        Fx.run(() -> window.navigateTo(loose));
        Fx.run(() -> app.settings.update(s -> s.files.gitPanelVisible = true));
        Fx.await("ohne Repository kein Git-Panel", 5, () -> !width(".git-panel"));
        Fx.run(() -> window.navigateTo(repo));
        Fx.run(() -> {
            app.settings.update(s -> {
                s.files.explorerVisible = true;
                s.files.gitPanelVisible = true;
            });
            stage.setWidth(1400);
        });
        Fx.await("beide Leisten", 5, () -> width(".explorer") && width(".git-panel"));
        Fx.run(() -> stage.setWidth(1000));
        Fx.await("hoechstens eine Leiste", 5, () -> !(width(".explorer") && width(".git-panel")));
        Fx.run(() -> stage.setWidth(760));
        Fx.await("nur noch der Inhalt", 5, () -> !width(".explorer") && !width(".git-panel"));
        // Ausdruecklich angeklickt kommt das Panel auch jetzt, und derselbe Knopf schliesst es wieder
        javafx.scene.control.Button toggle = Fx.get(() -> (javafx.scene.control.Button) window.lookup(".git-toggle"));
        Fx.run(toggle::fire);
        Fx.await("Git trotz schmalem Fenster", 5, () -> width(".git-panel") && toggle.getStyleClass().contains("on"));
        Fx.run(toggle::fire);
        Fx.await("wieder zu", 5, () -> !width(".git-panel"));
        Fx.run(toggle::fire);
        Fx.await("und wieder auf", 5, () -> width(".git-panel"));
        Fx.run(() -> stage.setWidth(1400));
        Fx.await("wieder beide", 5, () -> width(".explorer") && width(".git-panel"));
        Fx.run(() -> app.settings.update(s -> s.files.gitPanelVisible = false));
    }

    /** Ob die Seitenleiste mit diesem Inhalt offen und breit genug ist. */
    private static boolean width(String selector) {
        Node n = window.lookup(selector);
        while (n != null && !"SlidePanel".equals(n.getClass().getSimpleName())) n = n.getParent();
        return n != null && n.isVisible() && n.getLayoutBounds().getWidth() > 100;
    }

    @Test
    void findAndReplaceKeepBreakpointsAndUndoInOneStep() throws Exception {
        Path f = file("Ersetzen.py", "alt = 1\nb = 2\nc = 3\nd = 4\nalt = 5\n");
        Fx.run(() -> window.openFile(f));
        Fx.await("geladen", 5, () -> code().getLength() > 0);
        Fx.run(() -> {
            app.breakpoints.toggle(f, 3);
            app.commands.run("editor.replace");
            javafx.scene.control.TextField[] fields = window.lookupAll(".find-bar .text-field").toArray(javafx.scene.control.TextField[]::new);
            fields[0].setText("ALT");
            assertEquals("1 of 2", label(".find-bar .muted"), "ohne Gross- und Kleinschreibung");
            fields[1].setText("neu");
            button(".find-bar", "Replace all").fire();
            assertEquals("neu = 1\nb = 2\nc = 3\nd = 4\nneu = 5\n", code().getText());
            assertEquals(java.util.Set.of(3), app.breakpoints.of(f), "Haltepunkt bleibt in seiner Zeile");
            assertEquals("No matches", label(".find-bar .muted"));
            code().undo();
            assertEquals("alt = 1\nb = 2\nc = 3\nd = 4\nalt = 5\n", code().getText(), "ein Schritt zurueck");

            fields[0].setText("alt");
            button(".find-bar", "Replace").fire();
            assertEquals("neu = 1\nb = 2\nc = 3\nd = 4\nalt = 5\n", code().getText(), "einzeln");
            assertEquals("1 of 1", label(".find-bar .muted"), "der naechste ist markiert");
            ((javafx.scene.control.ToggleButton) window.lookup(".find-bar .toggle-button")).fire();
            fields[0].setText("ALT");
            assertEquals("No matches", label(".find-bar .muted"), "jetzt mit Gross- und Kleinschreibung");
            app.breakpoints.toggle(f, 3);
        });
    }

    @Test
    void changeFromOutsideKeepsBreakpoints() throws Exception {
        Path f = file("Aussen.py", "a = 1\nb = 2\nc = 3\nd = 4\ne = 5\n");
        Fx.run(() -> window.openFile(f));
        Fx.await("geladen", 5, () -> code().getLength() > 0);
        Fx.run(() -> app.breakpoints.toggle(f, 3));
        Files.writeString(f, "a = 10\nb = 2\nc = 3\nd = 4\ne = 50\n");
        Files.setLastModifiedTime(f, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5000));
        Fx.run(window::refreshShown);
        Fx.await("neu geladen", 5, () -> code().getText().startsWith("a = 10"));
        Fx.run(() -> {
            assertEquals(java.util.Set.of(3), app.breakpoints.of(f), "Haltepunkt bleibt in seiner Zeile");
            app.breakpoints.toggle(f, 3);
        });
    }

    private static String label(String selector) {
        return ((javafx.scene.control.Label) window.lookup(selector)).getText();
    }

    private static javafx.scene.control.Button button(String in, String text) {
        return window.lookup(in).lookupAll(".button").stream().filter(b -> b instanceof javafx.scene.control.Button x && text.equals(x.getText()))
                .map(javafx.scene.control.Button.class::cast).findFirst().orElseThrow(() -> new AssertionError(text));
    }

    @Test
    void tabsSitInTheTitleBar() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(dev.gimbal.terminal.ShellRegistry.isWindows());
        Fx.run(() -> stage.setMaximized(false));
        Fx.await("eigene Titelleiste", 5, () -> window.frame().isPresent() && stage.getScene().getY() < 2);
        Node strip = Fx.get(() -> window.lookup(".tab-strip"));
        Node tab = Fx.get(() -> window.lookup(".tab"));
        List<Node> buttons = Fx.get(() -> List.copyOf(window.lookupAll(".window-button")));
        assertEquals(3, buttons.size(), "minimieren, maximieren, schliessen");
        Fx.run(() -> {
            assertTrue(buttons.get(0).getParent().isVisible());
            dev.gimbal.theme.NativeFrame frame = window.frame().orElseThrow();
            Bounds free = strip.localToScene(strip.getLayoutBounds());
            assertEquals(dev.gimbal.theme.NativeFrame.HTCAPTION, frame.hitTest(free.getMaxX() - 6, free.getCenterY()), "freie Flaeche zieht das Fenster");
            Bounds t = tab.localToScene(tab.getLayoutBounds());
            assertEquals(dev.gimbal.theme.NativeFrame.HTCLIENT, frame.hitTest(t.getCenterX(), t.getCenterY()), "Tab bleibt klickbar");
            Bounds m = buttons.get(1).localToScene(buttons.get(1).getLayoutBounds());
            assertEquals(dev.gimbal.theme.NativeFrame.HTMAXBUTTON, frame.hitTest(m.getCenterX(), m.getCenterY()), "Snap-Layouts");
            Bounds x = buttons.get(2).localToScene(buttons.get(2).getLayoutBounds());
            assertEquals(dev.gimbal.theme.NativeFrame.HTCLIENT, frame.hitTest(x.getCenterX(), x.getCenterY()), "Schliessen ist ein JavaFX-Knopf");
            assertEquals(dev.gimbal.theme.NativeFrame.HTTOP, frame.hitTest(t.getCenterX(), 0), "oben in der Hoehe ziehen");
            Bounds c = window.lookup(".content-pane").localToScene(window.lookup(".content-pane").getLayoutBounds());
            assertEquals(dev.gimbal.theme.NativeFrame.HTCLIENT, frame.hitTest(c.getCenterX(), c.getCenterY()), "Inhalt");
        });

        Fx.run(() -> ((javafx.scene.control.Button) buttons.get(1)).fire());
        Fx.await("maximiert", 5, stage::isMaximized);
        Thread.sleep(300);
        Fx.run(() -> {
            Bounds t = tab.localToScreen(tab.getLayoutBounds());
            javafx.geometry.Rectangle2D screen = javafx.stage.Screen.getScreensForRectangle(t.getMinX(), t.getMinY(), 1, 1).get(0).getVisualBounds();
            Bounds s = strip.localToScreen(strip.getLayoutBounds());
            assertTrue(s.getMinY() >= screen.getMinY() - 0.5, "maximiert ragt nichts ueber den Bildschirm: " + s + " tab " + tab.localToScene(tab.getLayoutBounds()) + " " + screen);
            assertEquals(dev.gimbal.theme.NativeFrame.HTCLIENT, window.frame().orElseThrow().hitTest(t.getCenterX(), t.getCenterY()), "maximiert kein Rand");
        });
        Fx.run(() -> ((javafx.scene.control.Button) buttons.get(1)).fire());
        Fx.await("wieder normal", 5, () -> !stage.isMaximized());

        Fx.run(() -> app.settings.update(s -> s.window.tabsInTitleBar = false));
        Fx.await("Titelleiste von Windows", 5, () -> window.frame().isEmpty() && stage.getScene().getY() > 20 && !buttons.get(0).getParent().isVisible());
        Fx.run(() -> app.settings.update(s -> s.window.tabsInTitleBar = true));
        Fx.await("wieder eigene", 5, () -> window.frame().isPresent() && stage.getScene().getY() < 2);
    }

    @Test
    void everyCommandHasUniqueShortcut() {
        // Je Bereich eindeutig; Editor und Terminal duerfen ein allgemeines Kuerzel fuer sich umdeuten
        List<String> keys = app.commands.all().stream().filter(c -> !app.commands.shortcutOf(c).isBlank())
                .map(c -> c.scope() + " " + app.commands.shortcutOf(c)).toList();
        assertEquals(keys.size(), keys.stream().distinct().count(), keys.toString());
        keys.forEach(k -> assertTrue(dev.gimbal.core.CommandRegistry.parse(k.substring(k.indexOf(' ') + 1)).isPresent(), k));
    }
}
