package dev.gimbal;

import dev.gimbal.core.AppCommand;
import dev.gimbal.core.CommandRegistry;
import dev.gimbal.editor.EditorTab;
import dev.gimbal.ext.AppContext;
import dev.gimbal.home.HomeTab;
import dev.gimbal.run.ProjectTask;
import dev.gimbal.search.SearchPanel;
import dev.gimbal.terminal.RunResult;
import dev.gimbal.terminal.TerminalTab;
import dev.gimbal.ui.GimbalTab;
import dev.gimbal.ui.MainWindow;
import javafx.event.Event;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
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
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Projektsuche, eigene Tastenkuerzel, geteilte Ansicht und Projektaufgaben in der echten App. */
class WorkbenchTest {
    @TempDir(cleanup = CleanupMode.NEVER) // die Shell haelt den Ordner noch kurz offen
    static Path dir;
    private static TestApp test;
    private static MainWindow window;
    private static AppContext app;

    @BeforeAll
    static void launch() throws Exception {
        String start = dir.toRealPath().toString().replace("\\", "\\\\");
        test = TestApp.start(dir, "{\"version\":3,\"terminal\":{\"startDirectory\":\"" + start + "\"},\"lsp\":{\"enabled\":false}}");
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
        Fx.run(() -> app.settings.update(s -> s.keybindings.clear()));
    }

    private static GimbalTab active() {
        return test.active();
    }

    private static Path file(String name, String text) throws Exception {
        Path p = dir.toRealPath().resolve(name);
        Files.createDirectories(p.getParent());
        return Files.writeString(p, text);
    }

    private static KeyEvent key(KeyCode code, boolean ctrl, boolean shift) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, ctrl, false, false);
    }

    @Test
    void everyDefaultShortcutIsValidAndUnique() throws Exception {
        Fx.run(() -> {
            Set<String> seen = new HashSet<>();
            for (AppCommand c : app.commands.all()) {
                if (c.defaultShortcut().isEmpty()) continue;
                var combo = CommandRegistry.parse(c.defaultShortcut());
                assertTrue(combo.isPresent(), c.id() + ": " + c.defaultShortcut());
                assertTrue(seen.add(c.scope() + " " + combo.get()), "doppelt belegt: " + c.id());
                assertFalse(c.title().matches(".*\\((F\\d+|Alt|Shift|Ctrl).*\\)"), "Kuerzel gehoeren nicht in den Titel: " + c.title());
            }
        });
    }

    @Test
    void searchesTheProjectAndOpensAHit() throws Exception {
        file("src/Gast.java", "class Gast {\n    String name;\n    void begruessen() { name = \"nadel\"; }\n}\n");
        file("src/Sonst.java", "class Sonst {}\n");
        file("notiz.md", "Hier steckt die Nadel.\n");
        file("doppelt.txt", "nadel und Nadel\n");
        Fx.run(() -> window.navigateTo(dir.toRealPath()));
        Fx.run(() -> app.commands.run("search.project"));
        SearchPanel search = window.searchPanel();
        Fx.run(() -> {
            assertTrue(search.isVisible() && search.getScene() != null, "Suche steht in der linken Leiste");
            search.focus("nadel");
        });
        Fx.await("Treffer", 10, () -> search.results().size() == 3);
        assertEquals("4 results in 3 files", search.status());
        Fx.run(() -> {
            ListView<?> list = (ListView<?>) search.lookup(".search-results");
            assertEquals(6, list.getItems().size(), "drei Dateien, je eine Zeile; zwei Treffer in einer Zeile sind eine Zeile");
        });
        Fx.run(() -> {
            @SuppressWarnings("unchecked")
            ListView<Object> list = (ListView<Object>) search.lookup(".search-results");
            int row = list.getItems().indexOf(list.getItems().stream()
                    .filter(i -> i.toString().startsWith("Row[") && i.toString().contains("line=3")).findFirst().orElseThrow());
            list.getSelectionModel().select(row);
            Event.fireEvent(list, key(KeyCode.ENTER, false, false));
        });
        Fx.await("Datei an der Stelle offen", 10, () -> active() instanceof EditorTab e && "nadel".equals(e.selectedText()));
        Fx.run(() -> {
            CodeArea area = test.code();
            assertEquals(2, area.getCurrentParagraph(), "dritte Zeile");
            // Auswahl im Editor wird zur neuen Suche
            area.selectRange(2, 9, 2, 19);
            app.commands.run("search.project");
            assertEquals("begruessen", ((javafx.scene.control.TextField) search.lookup(".search-query")).getText());
        });
        Fx.await("neue Suche", 10, () -> search.results().size() == 1);
        Fx.run(() -> {
            search.focus("(");
            ((javafx.scene.control.ToggleButton) search.lookupAll(".search-option").stream()
                    .filter(n -> ".*".equals(((javafx.scene.control.ToggleButton) n).getText())).findFirst().orElseThrow()).setSelected(true);
        });
        Fx.await("Hinweis auf kaputten Ausdruck", 5, () -> search.status().startsWith("Invalid regular expression"));
        Fx.run(() -> app.commands.run("explorer.toggle"));
        Fx.run(() -> assertNull(search.getScene(), "Explorer verdraengt die Suche"));
    }

    @Test
    void editorShortcutsFollowTheSettings() throws Exception {
        Path f = file("zeilen.txt", "eins\n");
        Fx.run(() -> window.openFile(f));
        Fx.await("Datei geladen", 5, () -> test.code() != null && test.code().getText().equals("eins\n"));
        Fx.run(() -> {
            CodeArea area = test.code();
            area.requestFocus();
            area.moveTo(0);
            Event.fireEvent(area, key(KeyCode.D, true, false));
            assertEquals("eins\neins\n", area.getText(), "Ctrl+D verdoppelt die Zeile");
            app.settings.update(s -> s.keybindings.put("editor.duplicate", "Ctrl+Shift+K"));
            Event.fireEvent(area, key(KeyCode.D, true, false));
            assertEquals("eins\neins\n", area.getText(), "altes Kuerzel wirkt nicht mehr");
            Event.fireEvent(area, key(KeyCode.K, true, true));
            assertEquals("eins\neins\neins\n", area.getText(), "neues Kuerzel");
            Event.fireEvent(area, key(KeyCode.S, true, false));
            assertFalse(active().modifiedProperty().get(), "Ctrl+S speichert");
        });
        assertEquals("eins\neins\neins\n", Files.readString(f));
    }

    @Test
    void splitsTheViewAndMovesTabs() throws Exception {
        Path a = file("a.txt", "A\n");
        Path b = file("b.txt", "B\n");
        Fx.run(() -> window.openFile(a));
        Fx.run(() -> window.openFile(b));
        Fx.run(() -> {
            GimbalTab tabB = active();
            app.commands.run("view.split");
            assertTrue(window.isSplit());
            GimbalTab tabA = active();
            assertTrue(tabA.titleProperty().get().startsWith("a.txt"), "rechts der zuletzt benutzte andere Tab");
            assertEquals(tabB, window.besideTab().orElseThrow());
            assertEquals(2, window.lookupAll(".content-pane").stream().filter(n -> n.getScene() != null).count());

            app.commands.run("view.focusOther");
            assertEquals(tabB, active());
            assertEquals(tabA, window.besideTab().orElseThrow());

            app.commands.run("tab.next"); // ueberspringt den Tab, der schon nebenan steht
            assertNotEquals(tabA, active());
            assertInstanceOf(HomeTab.class, active());
            window.openTab(tabB);

            app.commands.run("view.moveOther");
            assertEquals(tabB, active(), "der Tab behaelt den Fokus");
            assertEquals(tabA, window.besideTab().orElseThrow(), "die Haelften haben getauscht");

            window.closeTab(tabA);
            assertTrue(window.isSplit(), "nebenan rueckt ein anderer Tab nach");
            assertInstanceOf(HomeTab.class, window.besideTab().orElseThrow());

            app.commands.run("view.split");
            assertFalse(window.isSplit());
            assertEquals(tabB, active());
            assertTrue(window.besideTab().isEmpty());
        });
    }

    @Test
    void runsProjectTasksAndReportsTheResult() throws Exception {
        assumeNode();
        Path proj = dir.toRealPath().resolve("web");
        file("web/package.json", "{\"scripts\":{\"test\":\"node -e \\\"process.exit(3)\\\"\",\"build\":\"node -e \\\"process.exit(0)\\\"\"}}");
        Path source = file("web/index.js", "console.log(1)\n");
        Fx.run(() -> window.navigateTo(proj));
        Fx.await("Projekt erkannt", 10, () -> window.runner().projectProperty().get() != null
                && window.runner().projectProperty().get().root().equals(proj));
        RunResult before = app.lastRun.get();
        Fx.run(() -> app.commands.run("run.test"));
        Fx.await("Test gelaufen", 90, () -> app.lastRun.get() != before && app.lastRun.get().exitCode() != 0);
        Fx.run(() -> {
            assertInstanceOf(TerminalTab.class, active(), "ohne Teilung wechselt die Ansicht ins Terminal");
            assertEquals("test", window.runner().lastTask().map(ProjectTask::name).orElseThrow());
        });
        Fx.await("Terminal wieder frei", 30, () -> active() instanceof TerminalTab t && t.isIdle());

        // Mit geteilter Ansicht laeuft der Build nebenan, der Editor behaelt den Fokus,
        // auch wenn das Terminal dafuer erst eingeblendet wird
        Fx.run(() -> {
            window.openFile(source);
            app.commands.run("view.split");
            app.commands.run("home.open");
            app.commands.run("view.focusOther");
        });
        Fx.run(() -> assertInstanceOf(HomeTab.class, window.besideTab().orElseThrow()));
        RunResult tested = app.lastRun.get();
        Fx.run(() -> {
            assertInstanceOf(EditorTab.class, active());
            app.commands.run("run.build");
        });
        Fx.await("Build gelaufen", 90, () -> app.lastRun.get() != tested && app.lastRun.get().exitCode() == 0);
        Thread.sleep(500);
        Fx.run(() -> {
            assertInstanceOf(EditorTab.class, active());
            javafx.scene.Node focus = window.getScene().getFocusOwner();
            assertTrue(focus == null || isInside(focus, active().content()), "Tastatur bleibt im Editor: " + focus);
            assertInstanceOf(TerminalTab.class, window.besideTab().orElseThrow());
        });
    }

    private static boolean isInside(javafx.scene.Node node, javafx.scene.Node parent) {
        for (javafx.scene.Node n = node; n != null; n = n.getParent()) {
            if (n == parent) return true;
        }
        return false;
    }

    private static void assumeNode() {
        org.junit.jupiter.api.Assumptions.assumeTrue(dev.gimbal.terminal.ShellRegistry.findOnPath(
                dev.gimbal.terminal.ShellRegistry.isWindows() ? "npm.cmd" : "npm").isPresent(), "npm fehlt");
    }
}
