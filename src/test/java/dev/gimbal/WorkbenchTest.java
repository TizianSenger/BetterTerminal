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
    void groupsTabsIntoSpacesPerProject() throws Exception {
        Path shop = file("shop/pom.xml", "<project/>").getParent();
        Path blog = file("blog/package.json", "{}").getParent();
        Path a = file("shop/src/Kasse.java", "class Kasse {}\n");
        Path b = file("blog/index.js", "1\n");
        Fx.run(() -> window.openFile(a));
        Fx.run(() -> window.openFile(b));
        Fx.run(() -> {
            assertEquals(blog, window.activeSpace(), "der Space folgt dem aktiven Tab");
            assertEquals(java.util.List.of("index.js"), stripTitles().stream().filter(t -> !"Start".equals(t)).toList(),
                    "die Leiste zeigt nur das aktive Projekt (und Tabs ohne Ordner wie Start)");
            assertEquals(3, window.lookupAll(".space-row").size(), "Home, shop, blog");
            window.selectSpace(shop);
            assertTrue(active().titleProperty().get().startsWith("Kasse.java"), "zuletzt benutzter Tab des Space: " + active().titleProperty().get());
            assertTrue(stripTitles().stream().anyMatch(t -> t.startsWith("Kasse.java")), "Leiste: " + stripTitles());
            assertFalse(stripTitles().stream().anyMatch(t -> t.startsWith("index.js")), "Leiste: " + stripTitles());
            app.commands.run("space.next");
            assertEquals(blog, window.activeSpace());
            window.closeTab(active());
            assertEquals(2, window.lookupAll(".space-row").size(), "ein Space ohne Tabs verschwindet");
            window.selectSpace(Path.of(""));
            assertInstanceOf(HomeTab.class, active());
        });
    }

    @Test
    void tilesShowTheBranchOfEveryOpenProject() throws Exception {
        Path one = file("eins/pom.xml", "<project/>");
        Path two = file("zwei/pom.xml", "<project/>");
        for (Path p : new Path[]{one, two}) dev.gimbal.git.GitService.init(p.getParent());
        Files.writeString(two.resolveSibling(".git").resolve("HEAD"), "ref: refs/heads/feature/kasse\n");
        Fx.run(() -> {
            window.openFile(two);
            window.openFile(one);
        });
        Fx.await("Branch an beiden Kacheln", 15, () -> window.lookupAll(".space-branch").size() == 2);
        Fx.run(() -> assertTrue(window.lookupAll(".space-branch").stream()
                .anyMatch(n -> "kasse".equals(((javafx.scene.control.Label) n).getText())), "auch das Projekt im Hintergrund"));
        // Wechsel des Branch von aussen im aktiven Projekt
        Files.writeString(one.resolveSibling(".git").resolve("HEAD"), "ref: refs/heads/neu\n");
        Fx.run(() -> app.git.refresh());
        Fx.await("neuer Branch", 10, () -> window.lookupAll(".space-branch").stream()
                .anyMatch(n -> "neu".equals(((javafx.scene.control.Label) n).getText())));
    }

    @Test
    void sameFileInOtherSpellingIsOneTab() throws Exception {
        Path f = file("klein/Gross.txt", "x");
        Fx.run(() -> {
            window.openFile(f);
            window.openFile(f.resolveSibling("..").resolve("klein").resolve("Gross.txt"));
            if (java.io.File.separatorChar == '\\') window.openFile(Path.of(f.toString().toUpperCase(java.util.Locale.ROOT)));
            assertEquals(1, window.tabs().stream().filter(EditorTab.class::isInstance).count());
        });
    }

    @Test
    void fastEnterInThePaletteRunsWhatWasTyped() throws Exception {
        Fx.run(() -> {
            app.commands.run("palette.commands");
            var input = (javafx.scene.control.TextField) window.lookup(".palette").lookup(".text-field");
            input.setText("Settings");
            input.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
        });
        Fx.await("Einstellungen offen", 5, () -> active() instanceof dev.gimbal.settings.SettingsTab);
    }

    @Test
    void secondCommandWaitsItsTurn() throws Exception {
        Fx.run(() -> window.openTerminal(null, dir.toRealPath()));
        Fx.await("Terminal bereit", 60, () -> active() instanceof TerminalTab t && t.isIdle());
        Fx.run(() -> {
            TerminalTab t = (TerminalTab) active();
            assertTrue(t.run(shell -> "echo eins"));
            assertFalse(t.run(shell -> "echo zwei"), "der erste ist noch unterwegs");
        });
        Fx.await("fertig", 30, () -> active() instanceof TerminalTab t && t.isIdle() && t.view().search("eins") > 0);
        Fx.run(() -> {
            double size = app.prefs().terminal.fontSize;
            javafx.scene.Node view = ((TerminalTab) active()).view();
            view.fireEvent(new javafx.scene.input.ScrollEvent(javafx.scene.input.ScrollEvent.SCROLL, 0, 0, 0, 0, false, true, false, false, false, false,
                    0, 40, 0, 40, javafx.scene.input.ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                    javafx.scene.input.ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
            assertEquals(size + 1, app.prefs().terminal.fontSize, "Strg+Mausrad");
            app.settings.update(s -> s.terminal.fontSize = size);
        });
    }

    @Test
    void closingATerminalEndsItsBuild() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(java.io.File.separatorChar == '\\');
        java.util.List<String> seen = new java.util.concurrent.CopyOnWriteArrayList<>();
        Runnable stop = app.work.add(new dev.gimbal.ext.WorkEvents.Listener() {
            @Override
            public void started(dev.gimbal.ext.WorkEvents.Task task) { seen.add("start " + task); }

            @Override
            public void finished(dev.gimbal.ext.WorkEvents.Finished f) { seen.add("ende " + f.task()); }
        });
        try {
            Fx.run(() -> window.openTerminal(app.shells.resolve("powershell"), dir.toRealPath()));
            Fx.await("Terminal bereit", 60, () -> active() instanceof TerminalTab t && t.isIdle());
            Fx.run(() -> ((TerminalTab) active()).run(shell -> "function make { Start-Sleep 30 }; make"));
            Fx.await("Build laeuft", 20, () -> seen.contains("start BUILD"));
            Fx.run(() -> {
                TerminalTab t = (TerminalTab) active();
                t.busyProperty().set(false); // sonst kaeme die Rueckfrage
                window.closeTab(t);
            });
            assertEquals(java.util.List.of("start BUILD", "ende BUILD"), seen);
        } finally {
            stop.run();
        }
    }

    private static java.util.List<String> stripTitles() {
        // aus den Labels, nicht aus gezeichnetem Text: frisch aufgebaute Tabs sind noch nicht gezeichnet
        return window.lookupAll(".tab-strip .tab").stream()
                .map(n -> ((javafx.scene.control.Label) n.lookup(".label")).getText()).toList();
    }

    @Test
    void shortcutsPageIsGroupedAndFilters() throws Exception {
        Fx.run(() -> {
            app.commands.run("settings.open");
            ((dev.gimbal.settings.SettingsTab) active()).select("Shortcuts");
        });
        Fx.run(() -> {
            javafx.scene.Node page = active().content();
            var chips = page.lookupAll(".key-chip").stream().map(n -> ((javafx.scene.control.Button) n).getText()).toList();
            assertTrue(chips.containsAll(java.util.List.of("Find and open", "Tabs and layout", "Editing", "Code", "Run and test", "Terminal")), chips.toString());
            assertFalse(chips.contains("Extensions"), "alles Eingebaute hat einen eigenen Abschnitt");
            String text = TestApp.text(page);
            assertTrue(text.contains("Rename symbol"), "ohne Praefix Code:");
            assertTrue(text.contains("Only in the editor"));
            page.lookupAll(".key-chip").forEach(n -> ((javafx.scene.control.Button) n).fire()); // springen wirft nicht
            ((javafx.scene.control.TextField) page.lookup(".keys-filter")).setText("rename");
            var visible = page.lookupAll(".section-title").stream()
                    .filter(n -> n.getParent().isVisible()).map(n -> ((javafx.scene.control.Label) n).getText()).toList();
            assertEquals(java.util.List.of("Code", "All shortcuts"), visible);
        });
    }

    @Test
    void resetBringsTheDefaultsBackAfterAsking() throws Exception {
        Fx.run(() -> {
            app.settings.update(s -> {
                s.appearance.theme = "gimbal-dark";
                s.terminal.fontSize = 22;
                s.keybindings.put("file.find", "F9");
                s.home.todos.add(new dev.gimbal.core.Settings.Todo("bleibt"));
            });
            app.commands.run("settings.open");
            ((dev.gimbal.settings.SettingsTab) active()).select("Terminal");
        });
        pressReset("Cancel");
        Fx.run(() -> assertEquals(22, app.prefs().terminal.fontSize, "abgebrochen: nichts passiert"));
        pressReset("Reset");
        Fx.run(() -> {
            assertEquals(14, app.prefs().terminal.fontSize);
            assertTrue(TestApp.text(active().content()).contains("14 px"), "die offene Seite zeigt die neuen Werte");
            assertEquals("gimbal-ink", app.themes.current().id());
            assertTrue(app.prefs().keybindings.isEmpty());
            assertEquals("bleibt", app.prefs().home.todos.get(app.prefs().home.todos.size() - 1).text);
            app.settings.update(s -> s.home.todos.clear());
        });
    }

    @Test
    void editorPreviewFollowsTheSettingsAndCanBeTypedIn() throws Exception {
        Fx.run(() -> {
            app.commands.run("settings.open");
            ((dev.gimbal.settings.SettingsTab) active()).select("Editor");
        });
        Fx.run(() -> {
            var area = (org.fxmisc.richtext.CodeArea) active().content().lookup(".code-area");
            assertTrue(area.getText().contains("\n    String greet"));
            app.settings.update(s -> s.editor.tabSize = 2);
            assertTrue(area.getText().contains("\n  String greet"));
            app.settings.update(s -> s.editor.wordWrap = true);
            assertTrue(area.isWrapText());
            area.replaceText("");
            Event.fireEvent(area, new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_TYPED, "(", "", KeyCode.UNDEFINED, false, false, false, false));
            assertEquals("()", area.getText(), "Klammern schliessen sich wie im Editor");
            app.settings.update(s -> s.editor = new dev.gimbal.core.Settings.Editor());
            ((dev.gimbal.settings.SettingsTab) active()).select("Terminal");
            assertNotNull(active().content().lookup(".settings-preview"));
        });
    }

    private static void pressReset(String answer) throws Exception {
        javafx.application.Platform.runLater(() -> active().content().lookupAll(".nav-button").stream()
                .filter(n -> n instanceof javafx.scene.control.Button).map(n -> (javafx.scene.control.Button) n).findFirst().orElseThrow().fire());
        answer(answer);
    }

    private static void answer(String answer) throws Exception {
        Fx.await("Rueckfrage", 5, () -> dialogButton(answer) != null);
        Fx.run(() -> dialogButton(answer).fire());
        Fx.await("Rueckfrage zu", 5, () -> dialogButton(answer) == null);
    }

    private static javafx.scene.control.Button dialogButton(String text) {
        return javafx.stage.Window.getWindows().stream().filter(w -> w.getScene() != null && w.getScene().getRoot() instanceof javafx.scene.control.DialogPane)
                .flatMap(w -> w.getScene().getRoot().lookupAll(".button").stream()).map(n -> (javafx.scene.control.Button) n)
                .filter(b -> b.getText().equals(text)).findFirst().orElse(null);
    }

    @Test
    void replacesInTheProjectAndTakesItBack() throws Exception {
        Path open = file("ersetzen/offen.txt", "Apfel und Apfel\nBirne\n");
        Path closed = file("ersetzen/zu.txt", "ein Apfel\r\n");
        Path other = file("ersetzen/anders.txt", "Apfel\n");
        Fx.run(() -> {
            window.navigateTo(open.getParent());
            window.openFile(open);
        });
        Fx.await("geladen", 5, () -> test.code() != null && test.code().getText().startsWith("Apfel"));
        Fx.run(() -> test.code().appendText("Apfel ungespeichert\n"));
        SearchPanel search = window.searchPanel();
        Fx.run(() -> {
            app.commands.run("search.replace");
            search.focus("Apfel");
            ((javafx.scene.control.TextField) search.lookup(".search-replacement")).setText("Kirsche");
        });
        Fx.await("auch Ungespeichertes gefunden", 10, () -> "5 results in 3 files".equals(search.status()));
        Files.writeString(other, "Apfel, von aussen geaendert\n");
        Fx.run(() -> {
            search.applyCss();
            search.layout();
        });
        javafx.application.Platform.runLater(() -> searchButton("Replace all").fire());
        answer("Replace all");
        Fx.await("ersetzt", 10, () -> search.status().startsWith("1 result"));
        assertEquals("ein Kirsche\r\n", Files.readString(closed));
        assertEquals("Apfel, von aussen geaendert\n", Files.readString(other), "seit der Suche geaendert: bleibt");
        Fx.run(() -> {
            assertEquals("Kirsche und Kirsche\nBirne\nKirsche ungespeichert\n", test.code().getText());
            assertTrue(active().modifiedProperty().get(), "offene Datei bleibt ungespeichert");
            assertTrue(TestApp.text(search).contains("Left alone"), TestApp.text(search));
            searchButton("Undo").fire();
        });
        Fx.await("zurueck", 10, () -> "5 results in 3 files".equals(search.status()));
        assertEquals("ein Apfel\r\n", Files.readString(closed));
        Fx.run(() -> assertEquals("Apfel und Apfel\nBirne\nApfel ungespeichert\n", test.code().getText()));
    }

    private static javafx.scene.control.Button searchButton(String text) {
        return window.searchPanel().lookupAll(".button").stream().map(javafx.scene.control.Button.class::cast)
                .filter(b -> text.equals(b.getText())).findFirst().orElseThrow();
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
        Fx.await("Treffer", 10, () -> "4 results in 3 files".equals(search.status()));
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
            assertFalse(window.isSplit(), "mit dem Tab einer Haelfte endet die Teilung");
            assertEquals(tabB, active());
            assertTrue(window.besideTab().isEmpty());

            app.commands.run("view.split");
            assertTrue(window.isSplit());
            app.commands.run("view.split");
            assertFalse(window.isSplit());
        });
    }

    @Test
    void dragsTabsIntoAHalf() throws Exception {
        Path a = file("links.txt", "L\n");
        Path b = file("rechts.txt", "R\n");
        Fx.run(() -> window.openFile(a));
        Fx.run(() -> window.openFile(b));
        GimbalTab[] t = new GimbalTab[2];
        Fx.run(() -> {
            t[1] = active();
            t[0] = window.tabs().stream().filter(x -> x.titleProperty().get().startsWith("links")).findFirst().orElseThrow();
            // links.txt ist verdeckt und wird in die rechte Haelfte gezogen
            drag("links.txt", 0.75);
            assertTrue(window.isSplit());
            assertEquals(t[0], active(), "der gezogene Tab hat den Fokus");
            assertEquals(t[1], window.besideTab().orElseThrow(), "links bleibt, was vorher offen war");
            assertFalse(window.lookup(".drop-zone").isVisible());

            // rechts.txt von links nach rechts: die Haelften tauschen
            drag("rechts.txt", 0.9);
            assertEquals(t[1], active());
            assertEquals(t[0], window.besideTab().orElseThrow());

            // Ablegen auf der eigenen Haelfte aendert nichts
            drag("rechts.txt", 0.9);
            assertEquals(t[1], active());
            assertEquals(t[0], window.besideTab().orElseThrow());
        });
    }

    /** Zieht den Tab aus der Leiste und laesst ihn bei diesem Anteil der Breite ueber dem Inhalt los. */
    private static void drag(String title, double atWidth) {
        javafx.scene.Node header = window.lookupAll(".tab").stream()
                .filter(n -> TestApp.text(n).contains(title)).findFirst().orElseThrow();
        javafx.geometry.Bounds h = header.localToScene(header.getLayoutBounds());
        javafx.scene.Node area = window.lookup(".content-split");
        javafx.geometry.Bounds c = area.localToScene(area.getLayoutBounds());
        double x = c.getMinX() + c.getWidth() * atWidth;
        double y = c.getMinY() + c.getHeight() / 2;
        Event.fireEvent(header, mouse(javafx.scene.input.MouseEvent.MOUSE_PRESSED, h.getCenterX(), h.getCenterY()));
        Event.fireEvent(header, mouse(javafx.scene.input.MouseEvent.MOUSE_DRAGGED, x, y));
        assertTrue(window.lookup(".drop-zone").isVisible(), "Ziel wird angezeigt");
        Event.fireEvent(header, mouse(javafx.scene.input.MouseEvent.MOUSE_RELEASED, x, y));
    }

    private static javafx.scene.input.MouseEvent mouse(javafx.event.EventType<javafx.scene.input.MouseEvent> type, double x, double y) {
        return new javafx.scene.input.MouseEvent(type, x, y, x, y, javafx.scene.input.MouseButton.PRIMARY, 1,
                false, false, false, false, true, false, false, false, false, false, null);
    }

    @Test
    void runsASingleFileWithoutProject() throws Exception {
        assumeNode();
        Path f = file("solo/hallo.mjs", "console.log('hallo')\n");
        Fx.run(() -> window.openFile(f));
        Fx.await("Datei statt Projekt", 10, () -> window.runner().fileProperty().get() != null
                && window.runner().projectProperty().get() == null);
        Fx.run(() -> {
            assertEquals("hallo.mjs", window.runner().fileProperty().get().name());
            assertTrue(window.lookup(".run-bar").isVisible(), "Play-Knopf auch ohne Projekt");
        });
        RunResult before = app.lastRun.get();
        Fx.run(() -> app.commands.run("run.run"));
        Fx.await("Datei gelaufen", 90, () -> app.lastRun.get() != before && app.lastRun.get().exitCode() == 0);
        Fx.run(() -> {
            window.openTab(new HomeTab(app));
            assertNull(window.runner().fileProperty().get(), "Startseite hat nichts zu starten");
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
        Fx.run(() -> assertEquals(1, window.lookupAll(".space-failed").size(), "die Kachel merkt sich den Fehlschlag"));
        Fx.run(() -> {
            // Tabs umsortieren meldet alle als entfernt und neu
            var tabs = window.lookupAll(".tab").stream().sorted(java.util.Comparator.comparingDouble(n -> n.localToScene(0, 0).getX())).toList();
            var last = tabs.get(tabs.size() - 1);
            var first = tabs.get(0).localToScene(tabs.get(0).getBoundsInLocal());
            var from = last.localToScene(last.getBoundsInLocal());
            TestApp.mouse(last, javafx.scene.input.MouseEvent.MOUSE_PRESSED, from.getCenterX(), from.getCenterY());
            TestApp.mouse(last, javafx.scene.input.MouseEvent.MOUSE_DRAGGED, first.getMinX() + 5, first.getCenterY());
            TestApp.mouse(last, javafx.scene.input.MouseEvent.MOUSE_RELEASED, first.getMinX() + 5, first.getCenterY());
            assertEquals(1, window.lookupAll(".space-failed").size(), "Umsortieren vergisst den Fehlschlag nicht");
        });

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
            assertTrue(window.lookupAll(".space-failed").isEmpty(), "der naechste gute Lauf nimmt ihn weg");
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

    /** Was die Leiste unten ueber Gimbals eigene Arbeit sagt; nur auf dem JavaFX-Thread aufrufen. */
    private static String activity() {
        return app.activity.recent().isEmpty() ? "" : app.activity.recent().get(0).text();
    }

    @Test
    void projectGroupJoinsFrontendAndBackend() throws Exception {
        Path shop = Files.createDirectories(dir.toRealPath().resolve("shop"));
        Path front = Files.createDirectories(shop.resolve("frontend"));
        Path back = Files.createDirectories(shop.resolve("backend"));
        Files.writeString(front.resolve("package.json"), "{\"scripts\":{\"start\":\"node -e \\\"console.log('front up')\\\"\"}}");
        Files.writeString(back.resolve("package.json"), "{\"scripts\":{\"start\":\"node -e \\\"console.log('back up')\\\"\"}}");
        Files.writeString(front.resolve("api.js"), "fetch('/api/orders')\n");
        Path controller = Files.writeString(back.resolve("Orders.java"), "@GetMapping(\"/api/orders\")\n");
        Path file = shop.resolve("shop" + dev.gimbal.core.ProjectGroup.ENDING);
        Files.writeString(file, "{ \"name\": \"Shop\", \"folders\": [\"frontend\", \"backend\"] }");
        try {
            // Ein Klick auf die Datei oeffnet die Gruppe: ein Terminal im ersten Ordner, eine Kachel "Shop"
            Fx.run(() -> window.openFile(file));
            Fx.await("Terminal im Frontend", 20, () -> active() instanceof TerminalTab t && t.isIdle() && t.directory().filter(front::equals).isPresent());
            Path key = file.toAbsolutePath().normalize();
            Fx.run(() -> {
                assertEquals(key, window.activeSpace());
                assertEquals("Shop", dev.gimbal.ui.Spaces.name(key));
            });
            // Der Explorer zeigt beide Ordner nebeneinander
            Fx.await("Explorer mit Gruppe", 10, () -> {
                javafx.scene.control.TreeView<?> tree = (javafx.scene.control.TreeView<?>) window.lookup(".explorer .tree-view");
                return tree.getRoot() != null && tree.getRoot().getChildren().size() == 2
                        && tree.getRoot().getChildren().get(1).getValue().equals(back);
            });
            // Eine Datei im Backend gehoert zum selben Projekt
            Fx.run(() -> window.openFile(controller));
            Fx.await("Datei offen", 10, () -> active() instanceof EditorTab);
            Fx.run(() -> assertEquals(key, window.activeSpace(), "Backend und Frontend sind ein Space"));
            // Das Git-Panel bietet beide Repositories zum Umschalten an
            for (Path repo : new Path[]{front, back}) new ProcessBuilder("git", "init", "-q").directory(repo.toFile()).start().waitFor();
            Fx.run(() -> { app.git.refresh(); if (window.lookup(".git-panel") == null || !window.lookup(".git-panel").isVisible()) app.commands.run("git.panel"); });
            Fx.await("zwei Repositories", 20, () -> window.lookupAll(".git-repo").size() == 2);
            Fx.run(() -> window.lookupAll(".git-repo").stream().map(n -> (javafx.scene.control.Button) n).filter(b -> b.getText().equals("frontend")).findFirst().orElseThrow().fire());
            Fx.await("Frontend im Git-Panel", 20, () -> app.git.status() != null && app.git.status().root().endsWith("frontend"));
            Fx.run(() -> app.commands.run("git.panel"));
            // Die Suche laeuft ueber beide
            var found = dev.gimbal.search.ProjectSearch.run(key, new dev.gimbal.search.ProjectSearch.Query("/api/orders", false, false, false, "", ""), () -> false);
            assertEquals(2, found.files().size(), "in beiden Repositories: " + found.files());
            assertEquals("Shop (frontend, backend)", dev.gimbal.search.ProjectSearch.describeRoot(key));
            // Alles starten: jeder Teil in seinem Terminal
            Fx.run(() -> app.commands.run("group.runAll"));
            Fx.await("beide gestartet", 30, () -> activity().startsWith("Started frontend (npm run start), backend (npm run start)"));
            Fx.await("zwei Terminals", 30, () -> window.tabs().stream().filter(t -> t instanceof TerminalTab x && x.directory().filter(back::equals).isPresent()).count() == 1);
            // Von Hand ergaenzt: Gimbal liest die Datei neu
            Path docs = Files.createDirectories(shop.resolve("docs"));
            Fx.run(window::refreshShown); // merkt sich den Stand der Datei
            Thread.sleep(300);
            Files.writeString(file, "{ \"name\": \"Shop\", \"folders\": [\"frontend\", \"backend\", \"docs\"] }");
            Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 60_000));
            Fx.await("drei Ordner", 15, () -> {
                window.refreshShown();
                return app.groups.all().size() == 1 && app.groups.all().get(0).folders().contains(docs);
            });
            // Schliessen: Die Ordner sind wieder einzelne Projekte
            Fx.run(() -> app.commands.run("group.close"));
            Fx.await("Gruppe zu", 10, () -> app.groups.all().isEmpty() && !key.equals(window.activeSpace()));
            Fx.run(() -> assertTrue(activity().startsWith("Closed project group Shop"), activity()));
        } finally {
            Fx.run(() -> app.groups.all().forEach(app.groups::close));
        }
    }

    private static void git(Path in, String... args) throws Exception {
        java.util.List<String> c = new java.util.ArrayList<>(java.util.List.of("git", "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                "-c", "init.defaultBranch=main", "-c", "commit.gpgsign=false"));
        c.addAll(java.util.List.of(args));
        Process p = new ProcessBuilder(c).directory(in.toFile()).redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        p.waitFor();
    }

    @Test
    void mergeConflictsAreResolvedInTheirOwnView() throws Exception {
        Path repo = Files.createDirectories(dir.toRealPath().resolve("konflikt"));
        Path f = repo.resolve("farbe.txt");
        git(repo, "init", "-q");
        Files.writeString(f, "kopf\nrot\nende\n");
        git(repo, "add", ".");
        git(repo, "commit", "-q", "-m", "start");
        git(repo, "checkout", "-q", "-b", "feature");
        Files.writeString(f, "kopf\nblau\nende\n");
        git(repo, "commit", "-q", "-am", "blau");
        git(repo, "checkout", "-q", "main");
        Files.writeString(f, "kopf\ngruen\nende\n");
        git(repo, "commit", "-q", "-am", "gruen");
        git(repo, "merge", "feature"); // endet mit einem Konflikt
        assertTrue(Files.readString(f).contains("<<<<<<<"), "Konflikt angelegt");

        Fx.run(() -> {
            window.navigateTo(repo);
            if (window.lookup(".git-panel") == null || !window.lookup(".git-panel").isVisible()) app.commands.run("git.panel");
        });
        Fx.await("Konflikt im Git-Panel", 20, () -> app.git.status() != null && app.git.status().conflicts().size() == 1
                && window.lookupAll(".file-row").stream().anyMatch(n -> TestApp.text(n).contains("farbe.txt")));
        Fx.run(() -> {
            javafx.scene.Node row = window.lookupAll(".file-row").stream().filter(n -> TestApp.text(n).contains("farbe.txt")).findFirst().orElseThrow();
            TestApp.mouse(row, javafx.scene.input.MouseEvent.MOUSE_CLICKED, 0, 0);
        });
        Fx.await("Konfliktansicht", 10, () -> active() instanceof dev.gimbal.git.ConflictTab c && c.open() == 1);
        // Unter Last ist die Ansicht erst einen Moment spaeter ausgelegt
        Fx.await("beide Seiten zu sehen", 10, () -> TestApp.text(active().content()).contains("gruen") && TestApp.text(active().content()).contains("blau"));
        Fx.run(() -> {
            ((dev.gimbal.git.ConflictTab) active()).resolve(0, dev.gimbal.git.Conflicts.Choice.THEIRS);
            javafx.scene.control.Button save = (javafx.scene.control.Button) active().content().lookupAll(".button").stream()
                    .filter(b -> b instanceof javafx.scene.control.Button x && "Save and mark resolved".equals(x.getText())).findFirst().orElseThrow();
            save.fire();
        });
        Fx.await("geloest", 20, () -> app.git.status() != null && app.git.status().conflicts().isEmpty() && !(active() instanceof dev.gimbal.git.ConflictTab));
        assertEquals("kopf\nblau\nende\n", Files.readString(f).replace("\r\n", "\n"));
        Fx.run(() -> app.commands.run("git.panel"));
    }

    private static javafx.scene.control.Button buttonIn(javafx.scene.Node where, String title) {
        return where.lookupAll(".button").stream().map(javafx.scene.control.Button.class::cast)
                .filter(b -> title.equals(b.getText()) || b.getAccessibleText() != null && b.getAccessibleText().startsWith(title)).findFirst().orElse(null);
    }

    /** Rebase bis zum Konflikt, im Editor aufloesen, im Panel weitermachen; danach einen Commit uebernehmen. */
    @Test
    void rebaseConflictIsResolvedInTheEditor() throws Exception {
        Path repo = Files.createDirectories(dir.toRealPath().resolve("rebase"));
        Path f = repo.resolve("farbe.txt");
        git(repo, "init", "-q");
        git(repo, "config", "user.name", "Test");
        git(repo, "config", "user.email", "test@example.invalid");
        git(repo, "config", "commit.gpgsign", "false");
        Files.writeString(f, "kopf\nrot\nende\n");
        git(repo, "add", ".");
        git(repo, "commit", "-q", "-m", "start");
        git(repo, "checkout", "-q", "-b", "feature");
        Files.writeString(f, "kopf\nblau\nende\n");
        git(repo, "commit", "-q", "-am", "blau");
        Files.writeString(repo.resolve("extra.txt"), "extra\n");
        git(repo, "add", ".");
        git(repo, "commit", "-q", "-m", "extra");
        git(repo, "branch", "nur-blau", "feature~1");
        git(repo, "checkout", "-q", "main");
        Files.writeString(f, "kopf\ngruen\nende\n");
        git(repo, "commit", "-q", "-am", "gruen");

        Fx.run(() -> {
            window.navigateTo(repo);
            app.commands.run("git.continue"); // nichts zu tun: nur ein Hinweis
            app.commands.run("git.rebase");
        });
        javafx.scene.Node panel = Fx.get(() -> window.lookup(".git-panel"));
        try {
            Fx.await("Repository im Panel", 20, () -> app.git.status() != null && app.git.status().root().equals(repo));
            choose(repo, "git.rebase", "nur-blau");
            Fx.await("Rueckfrage", 10, () -> dialogButton("Rebase") != null);
            Fx.run(() -> dialogButton("Rebase").fire());
            Fx.await("angehalten", 20, () -> TestApp.text(panel).contains("Rebase in progress"));
            assertTrue(Fx.get(() -> buttonIn(panel, "Continue").isDisabled()), "erst aufloesen");

            Fx.run(() -> window.openFile(f));
            Fx.await("Hinweis im Editor", 10, () -> active().content().lookup(".conflict-hint") != null
                    && TestApp.text(active().content().lookup(".conflict-hint")).contains("1 merge conflict"));
            Fx.run(() -> {
                assertFalse(active().content().lookupAll(".conflict-theirs-line").isEmpty(), "die andere Seite ist gefaerbt");
                buttonIn(active().content(), "Next conflict").fire();
                buttonIn(active().content(), "Previous conflict").fire();
                buttonIn(active().content(), "Take both").fire();
            });
            assertEquals("kopf\nblau\ngruen\nende\n", Fx.get(() -> ((dev.gimbal.editor.EditorTab) active()).text().orElseThrow()));
            assertTrue(Fx.get(() -> active().content().lookupAll(".conflict-theirs-line").isEmpty()), "Farben wieder weg");
            Fx.run(() -> buttonIn(active().content(), "Mark as resolved").fire());
            Fx.await("geloest", 20, () -> !buttonIn(panel, "Continue").isDisabled() && active().content().lookup(".conflict-hint") == null);
            Fx.run(() -> buttonIn(panel, "Continue").fire());
            Fx.await("fertig", 20, () -> app.git.status().operation().isEmpty() && !TestApp.text(panel).contains("in progress"));
            assertEquals("kopf\nblau\ngruen\nende\n", Files.readString(f).replace("\r\n", "\n"));

            choose(repo, "git.cherryPick", "feature");
            Fx.await("nur dort", 20, () -> TestApp.text(panel).contains("Only in feature") && buttonIn(panel, "Cherry-pick") != null);
            Fx.run(() -> buttonIn(panel, "Cherry-pick").fire());
            Fx.await("uebernommen", 20, () -> Files.exists(repo.resolve("extra.txt")) && TestApp.text(panel).contains("already here"));
            Fx.run(() -> buttonIn(panel, "Close this list").fire());
            assertFalse(Fx.get(() -> TestApp.text(panel).contains("already here")));
        } finally {
            Fx.run(() -> app.commands.run("git.panel"));
        }
    }

    /** Oeffnet das Menue mit den Branches und waehlt einen. */
    private static void choose(Path repo, String command, String branch) throws Exception {
        Fx.run(() -> {
            hideMenus();
            app.commands.run(command);
        });
        Fx.await("Menue mit " + branch + " in " + repo, 10, () -> menuItem(branch) != null);
        // Nicht warten: Der Eintrag kann eine Rueckfrage oeffnen
        javafx.application.Platform.runLater(() -> {
            javafx.scene.control.MenuItem item = menuItem(branch);
            hideMenus();
            item.fire();
        });
    }

    private static javafx.scene.control.MenuItem menuItem(String text) {
        return javafx.stage.Window.getWindows().stream().filter(javafx.scene.control.ContextMenu.class::isInstance).map(javafx.scene.control.ContextMenu.class::cast)
                .flatMap(m -> m.getItems().stream()).filter(i -> text.equals(i.getText())).findFirst().orElse(null);
    }

    private static void hideMenus() {
        java.util.List.copyOf(javafx.stage.Window.getWindows()).stream().filter(javafx.scene.control.ContextMenu.class::isInstance).forEach(javafx.stage.Window::hide);
    }

    @Test
    void explorerCreatesRenamesAndNavigates() throws Exception {
        Path folder = Files.createDirectories(dir.toRealPath().resolve("explorer"));
        Files.createDirectories(folder.resolve("unterordner"));
        Files.writeString(folder.resolve("alt.txt"), "inhalt\n");
        Files.writeString(folder.resolve("Zebra.txt"), "");
        Files.writeString(folder.resolve(".versteckt"), "");
        Fx.run(() -> {
            app.settings.update(s -> s.files.showHidden = false);
            window.navigateTo(folder);
        });
        javafx.scene.control.TreeView<?> tree = Fx.get(() -> (javafx.scene.control.TreeView<?>) window.lookup(".explorer .tree-view"));
        Fx.await("Inhalt", 5, () -> names(tree).equals(java.util.List.of("unterordner", "alt.txt", "Zebra.txt")));

        javafx.scene.control.TextField filter = Fx.get(() -> (javafx.scene.control.TextField) window.lookup(".explorer .text-field"));
        Fx.run(() -> filter.setText("ZEB"));
        Fx.await("gefiltert", 5, () -> names(tree).equals(java.util.List.of("Zebra.txt")));
        Fx.run(() -> filter.fireEvent(key(KeyCode.ESCAPE, false, false)));
        Fx.await("Filter weg", 5, () -> names(tree).size() == 3);

        // Neue Datei ueber den Plus-Knopf; sie geht gleich im Editor auf
        javafx.application.Platform.runLater(() -> window.lookup(".explorer").lookupAll(".button").stream()
                .map(n -> (javafx.scene.control.Button) n).filter(b -> "New file".equals(b.getAccessibleText())).findFirst().orElseThrow().fire());
        type("neu.txt");
        answer("OK");
        Fx.await("neue Datei offen", 5, () -> active() instanceof EditorTab e && e.file().equals(folder.resolve("neu.txt")));
        assertTrue(Files.exists(folder.resolve("neu.txt")));

        // F2 benennt um; der offene Tab geht mit
        select(tree, "neu.txt");
        javafx.application.Platform.runLater(() -> tree.fireEvent(key(KeyCode.F2, false, false)));
        type("umbenannt.txt");
        answer("OK");
        Fx.await("umbenannt", 5, () -> Files.exists(folder.resolve("umbenannt.txt")) && !Files.exists(folder.resolve("neu.txt")));
        Fx.await("Tab folgt", 5, () -> window.tabs().stream().anyMatch(t -> t instanceof EditorTab e && e.file().equals(folder.resolve("umbenannt.txt")))
                && window.tabs().stream().noneMatch(t -> t instanceof EditorTab e && e.file().equals(folder.resolve("neu.txt"))));

        // Vorhandene Namen und Pfade aus dem Ordner heraus lehnt er ab
        select(tree, "umbenannt.txt");
        javafx.application.Platform.runLater(() -> tree.fireEvent(key(KeyCode.F2, false, false)));
        type("alt.txt");
        answer("OK");
        Fx.await("Name vergeben", 5, () -> toasts().contains("That name is already taken"));
        select(tree, "umbenannt.txt");
        javafx.application.Platform.runLater(() -> tree.fireEvent(key(KeyCode.F2, false, false)));
        type("..\\draussen.txt");
        answer("OK");
        Fx.await("ungueltig", 5, () -> toasts().contains("Invalid name"));
        assertFalse(Files.exists(dir.toRealPath().resolve("draussen.txt")));

        // Loeschen fragt; abgebrochen bleibt alles
        select(tree, "alt.txt");
        javafx.application.Platform.runLater(() -> tree.fireEvent(key(KeyCode.DELETE, false, false)));
        answer("Cancel");
        assertTrue(Files.exists(folder.resolve("alt.txt")));

        // Enter geht in den Ordner, Backspace wieder hinauf
        select(tree, "unterordner");
        Fx.run(() -> tree.fireEvent(key(KeyCode.ENTER, false, false)));
        Fx.await("im Unterordner", 5, () -> folder.resolve("unterordner").equals(app.workspace().directoryProperty().get()) && names(tree).isEmpty());
        Fx.run(() -> tree.fireEvent(key(KeyCode.BACK_SPACE, false, false)));
        Fx.await("wieder oben", 5, () -> folder.equals(app.workspace().directoryProperty().get()) && names(tree).contains("unterordner"));

        Fx.run(() -> app.settings.update(s -> s.files.showHidden = true));
        Fx.await("versteckte Dateien", 5, () -> names(tree).contains(".versteckt"));
        Fx.run(() -> app.settings.update(s -> s.files.showHidden = false));
    }

    private static java.util.List<String> names(javafx.scene.control.TreeView<?> tree) {
        return tree.getRoot() == null ? java.util.List.of() : tree.getRoot().getChildren().stream().map(i -> ((Path) i.getValue()).getFileName().toString()).toList();
    }

    private static void select(javafx.scene.control.TreeView<?> tree, String name) throws Exception {
        Fx.run(() -> {
            var item = tree.getRoot().getChildren().stream().filter(i -> ((Path) i.getValue()).getFileName().toString().equals(name)).findFirst().orElseThrow();
            @SuppressWarnings("unchecked")
            var model = (javafx.scene.control.MultipleSelectionModel<javafx.scene.control.TreeItem<?>>) (Object) tree.getSelectionModel();
            model.select(item);
            tree.requestFocus(); // wie ein Klick: Kuerzel wie F2 gelten dort, wo der Fokus ist
        });
    }

    /** Tippt in das Textfeld eines offenen Dialogs. */
    private static void type(String text) throws Exception {
        Fx.await("Eingabe", 5, () -> dialogField() != null);
        Fx.run(() -> dialogField().setText(text));
    }

    private static javafx.scene.control.TextField dialogField() {
        return javafx.stage.Window.getWindows().stream().filter(w -> w.getScene() != null && w.getScene().getRoot() instanceof javafx.scene.control.DialogPane)
                .flatMap(w -> w.getScene().getRoot().lookupAll(".text-field").stream()).map(n -> (javafx.scene.control.TextField) n).findFirst().orElse(null);
    }

    private static String toasts() {
        return TestApp.text(window.lookup(".toast-layer"));
    }

    private static void assumeNode() {
        org.junit.jupiter.api.Assumptions.assumeTrue(dev.gimbal.terminal.ShellRegistry.findOnPath(
                dev.gimbal.terminal.ShellRegistry.isWindows() ? "npm.cmd" : "npm").isPresent(), "npm fehlt");
    }
}
