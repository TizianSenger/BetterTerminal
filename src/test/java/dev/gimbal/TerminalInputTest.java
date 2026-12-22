package dev.gimbal;

import dev.gimbal.terminal.TerminalTab;
import dev.gimbal.terminal.TerminalView;
import dev.gimbal.ui.Native;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.control.ContextMenu;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.InputMethodEvent;
import javafx.scene.input.InputMethodTextRun;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Das Terminal so bedient, wie ein Mensch es tut: tippen, Enter, Mausrad, Auswahl mit Ziehen und Doppel- und
 * Dreifachklick, Ziehen ueber den Rand, Strg+Klick auf Adressen und Dateien, Kontextmenue, Einfuegen, Suchen,
 * Eingabe ueber ein Eingabefenster (IME) und Programme, die die Maus selbst wollen.
 */
class TerminalInputTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp app;
    private static TerminalTab tab;
    private static final List<String> opened = new CopyOnWriteArrayList<>();

    @BeforeAll
    static void start() throws Exception {
        app = TestApp.start(dir, "{\"version\":6}");
        Native.replace(new Native.Answers() {
            public File save(javafx.stage.FileChooser c, Window w) { return null; }
            public File open(javafx.stage.FileChooser c, Window w) { return null; }
            public List<File> openMany(javafx.stage.FileChooser c, Window w) { return null; }
            public File folder(javafx.stage.DirectoryChooser c, Window w) { return null; }
            public void outside(String what, Native.Action system) { opened.add(what); }
        });
        Files.writeString(dir.resolve("notiz.txt"), "eins\nzwei\ndrei\n");
        Fx.run(() -> app.window.openTerminal(app.app.shells.resolve("powershell"), dir.toRealPath()));
        Fx.await("Terminal", 10, () -> app.active() instanceof TerminalTab);
        tab = Fx.get(() -> (TerminalTab) app.active());
        Fx.await("Prompt", 60, () -> tab.isIdle());
    }

    @AfterAll
    static void stop() throws Exception {
        Native.replace(null);
        app.close();
    }

    private static TerminalView view() {
        return tab.view();
    }

    private static String screen() {
        return view().session().buffer().getScreenLines();
    }

    private static Object field(String name) throws Exception {
        Field f = TerminalView.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(view());
    }

    private static int scrollOffset() throws Exception {
        return Fx.get(() -> (int) field("scrollOffset"));
    }

    private static double cellWidth() throws Exception {
        return painter("cellWidth");
    }

    private static double cellHeight() throws Exception {
        return painter("cellHeight");
    }

    /** Groesse einer Zelle; der Maler ist nur im Paket sichtbar. */
    private static double painter(String method) throws Exception {
        return Fx.get(() -> {
            Object p = field("painter");
            java.lang.reflect.Method m = p.getClass().getDeclaredMethod(method);
            m.setAccessible(true);
            return (double) m.invoke(p);
        });
    }

    /** Mitte der Zelle in Zeile row (0 = oben auf dem Bildschirm), Spalte col, im Koordinatensystem der Szene. */
    private static Point2D cell(int row, int col) throws Exception {
        double w = cellWidth();
        double h = cellHeight();
        double pad = 10; // TerminalPainter.PAD
        return Fx.get(() -> view().localToScene(pad + col * w + w / 2, pad + row * h + h / 2));
    }

    /** Zeile auf dem Bildschirm, in der dieser Text zuerst steht. */
    private static int rowOf(String text) {
        String[] lines = screen().split("\n", -1);
        for (int i = 0; i < lines.length; i++) if (lines[i].contains(text)) return i;
        return -1;
    }

    /** Spalte, in der dieser Text in der Zeile steht. */
    private static int colOf(int row, String text) {
        return screen().split("\n", -1)[row].indexOf(text);
    }

    private static void mouse(EventType<MouseEvent> type, Point2D at, MouseButton button, int clicks, boolean shift, boolean ctrl) throws Exception {
        Fx.run(() -> view().fireEvent(new MouseEvent(type, at.getX(), at.getY(), at.getX(), at.getY(), button, clicks,
                shift, ctrl, false, false, button == MouseButton.PRIMARY, false, button == MouseButton.SECONDARY,
                false, false, true, null)));
    }

    private static void click(Point2D at, MouseButton button, int clicks, boolean shift, boolean ctrl) throws Exception {
        mouse(MouseEvent.MOUSE_PRESSED, at, button, clicks, shift, ctrl);
        mouse(MouseEvent.MOUSE_RELEASED, at, button, clicks, shift, ctrl);
    }

    private static void wheel(double delta, boolean shift) throws Exception {
        Fx.run(() -> {
            Point2D at = view().localToScene(40, 40);
            view().fireEvent(new ScrollEvent(ScrollEvent.SCROLL, at.getX(), at.getY(), at.getX(), at.getY(), shift, false, false, false,
                    false, false, 0, delta, 0, delta, ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                    ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
        });
    }

    private static void key(KeyCode code, boolean shift, boolean ctrl) throws Exception {
        Fx.run(() -> view().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, ctrl, false, false)));
    }

    private static void type(String text) throws Exception {
        Fx.run(() -> {
            for (char c : text.toCharArray()) {
                view().fireEvent(new KeyEvent(KeyEvent.KEY_TYPED, String.valueOf(c), "", KeyCode.UNDEFINED, false, false, false, false));
            }
        });
    }

    /** Tippt einen Befehl, schickt ihn mit Enter ab und wartet auf den naechsten Prompt. */
    private static void run(String command) throws Exception {
        Fx.await("Prompt vor " + command, 60, () -> tab.isIdle());
        type(command);
        key(KeyCode.ENTER, false, false);
        Thread.sleep(300);
        Fx.await("fertig: " + command, 60, () -> tab.isIdle());
    }

    @Test
    void handledLikeARealTerminal() throws Exception {
        run("1..120 | ForEach-Object { \"zeile$_\" }");
        Fx.await("Ausgabe", 20, () -> screen().contains("zeile120"));
        Thread.sleep(500); // der Prompt danach soll stehen, bevor gescrollt wird

        // Mausrad, Umschalt+Bild auf/ab und Tippen springt zurueck nach unten
        wheel(120, false);
        assertTrue(scrollOffset() > 0, "nach oben gescrollt");
        wheel(-120, false);
        key(KeyCode.PAGE_UP, true, false);
        assertTrue(scrollOffset() > 0);
        key(KeyCode.PAGE_DOWN, true, false);
        assertEquals(0, scrollOffset());
        wheel(120, false);
        type("x");
        assertEquals(0, scrollOffset(), "Tippen zeigt wieder den Prompt");
        key(KeyCode.BACK_SPACE, false, false);
        Fx.run(() -> view().fireEvent(new ScrollEvent(ScrollEvent.SCROLL, 1, 1, 1, 1, false, true, false, false, false, false,
                0, 120, 0, 120, ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null)));
        assertEquals(0, scrollOffset(), "Strg+Rad zoomt, statt zu scrollen");

        // Auswahl: Ziehen, Doppelklick waehlt das Wort, Dreifachklick die Zeile, Umschalt+Klick erweitert
        int row = rowOf("zeile118");
        assertTrue(row >= 0, screen());
        mouse(MouseEvent.MOUSE_PRESSED, cell(row, 0), MouseButton.PRIMARY, 1, false, false);
        mouse(MouseEvent.MOUSE_DRAGGED, cell(row, 3), MouseButton.PRIMARY, 1, false, false);
        mouse(MouseEvent.MOUSE_RELEASED, cell(row, 3), MouseButton.PRIMARY, 1, false, false);
        assertTrue(Fx.get(() -> view().hasSelection()));
        click(cell(row, 2), MouseButton.PRIMARY, 2, false, false);
        assertEquals("zeile118", Fx.get(() -> view().selectedText()).strip());
        click(cell(row + 1, 8), MouseButton.PRIMARY, 1, true, false);
        assertTrue(Fx.get(() -> view().selectedText()).contains("zeile119"), "Umschalt+Klick erweitert");
        click(cell(row, 2), MouseButton.PRIMARY, 3, false, false);
        assertTrue(Fx.get(() -> view().selectedText()).startsWith("zeile118"));

        // Strg+C kopiert die Auswahl, Strg+V fuegt ein
        key(KeyCode.C, false, true);
        assertTrue(Fx.get(() -> Clipboard.getSystemClipboard().getString()).contains("zeile118"));
        assertFalse(Fx.get(() -> view().hasSelection()));
        Fx.run(() -> {
            ClipboardContent c = new ClipboardContent();
            c.putString("echo eingefuegt");
            Clipboard.getSystemClipboard().setContent(c);
        });
        key(KeyCode.V, false, true);
        Fx.await("eingefuegt", 10, () -> screen().contains("echo eingefuegt"));
        key(KeyCode.ESCAPE, false, false);
        key(KeyCode.INSERT, true, false); // Umschalt+Einfg
        key(KeyCode.ESCAPE, false, false);
        Thread.sleep(300);

        // Ueber den oberen Rand ziehen scrollt, solange die Maus draussen bleibt
        mouse(MouseEvent.MOUSE_PRESSED, cell(row, 0), MouseButton.PRIMARY, 1, false, false);
        Point2D above = Fx.get(() -> view().localToScene(30, -60));
        mouse(MouseEvent.MOUSE_DRAGGED, above, MouseButton.PRIMARY, 1, false, false);
        Thread.sleep(600);
        assertTrue(scrollOffset() > 0, "beim Ziehen gescrollt");
        mouse(MouseEvent.MOUSE_DRAGGED, cell(row, 2), MouseButton.PRIMARY, 1, false, false);
        mouse(MouseEvent.MOUSE_RELEASED, cell(row, 2), MouseButton.PRIMARY, 1, false, false);
        key(KeyCode.PAGE_DOWN, true, false);
        key(KeyCode.PAGE_DOWN, true, false);
        key(KeyCode.PAGE_DOWN, true, false);
        Fx.run(() -> view().clearSelection());

        // Suchen: springt zum letzten Treffer, dann weiter und zurueck
        assertTrue(Fx.get(() -> view().search("zeile11")) >= 10);
        assertTrue(Fx.get(() -> view().stepMatch(1)) >= 1);
        assertTrue(Fx.get(() -> view().stepMatch(-1)) >= 1);
        assertEquals(0, (int) Fx.get(() -> view().search("gibt es nicht")));
        assertEquals(0, (int) Fx.get(() -> view().stepMatch(1)));
        Fx.run(() -> view().search(""));

        // Strg+Klick auf eine Adresse und auf eine Datei mit Zeile; die Hand zeigt sich schon vorher
        run("\"https://example.com/seite\"; \"notiz.txt:2\"");
        int link = rowOf("https://example.com/seite");
        mouse(MouseEvent.MOUSE_MOVED, cell(link, colOf(link, "https") + 4), MouseButton.NONE, 0, false, true);
        assertEquals(javafx.scene.Cursor.HAND, Fx.get(() -> view().getCursor()));
        mouse(MouseEvent.MOUSE_MOVED, cell(link, colOf(link, "https") + 4), MouseButton.NONE, 0, false, false);
        click(cell(link, colOf(link, "https") + 4), MouseButton.PRIMARY, 1, false, true);
        Fx.await("Adresse geoeffnet", 10, () -> opened.contains("https://example.com/seite"));
        click(cell(rowOf("notiz.txt:2"), colOf(rowOf("notiz.txt:2"), "notiz") + 2), MouseButton.PRIMARY, 1, false, true);
        Fx.await("Datei offen an Zeile 2", 10, () -> app.active() instanceof dev.gimbal.editor.EditorTab
                && app.code().getCurrentParagraph() == 1);
        Fx.run(() -> app.window.closeTab(app.active()));
        Fx.run(() -> app.window.bringToFront(tab));

        // Rechtsklick: das Kontextmenue mit den Befehlen zum Befehl darunter
        click(cell(rowOf("zeile120"), 2), MouseButton.SECONDARY, 1, false, false);
        Fx.await("Kontextmenue", 10, () -> Window.getWindows().stream().anyMatch(w -> w instanceof ContextMenu m && m.isShowing()));
        ContextMenu menu = Fx.get(() -> (ContextMenu) Window.getWindows().stream().filter(w -> w instanceof ContextMenu m && m.isShowing()).findFirst().orElseThrow());
        List<String> items = Fx.get(() -> menu.getItems().stream().map(javafx.scene.control.MenuItem::getText).filter(t -> t != null).toList());
        assertTrue(items.stream().anyMatch(t -> t.startsWith("Run “")), items.toString());
        Fx.run(() -> {
            menu.hide();
            for (var item : menu.getItems()) {
                if (item.getText() == null || item.getText().startsWith("Run “") || item.getText().equals("New terminal here")) continue;
                item.fire();
            }
        });
        Fx.run(() -> {
            // "Find …" hat die Suchleiste geoeffnet: Treffer, Enter vor und zurueck, Esc schliesst
            var field = (javafx.scene.control.TextField) tab.content().lookup(".terminal-search .text-field");
            field.setText("zeile10");
            field.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            field.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, true, false, false, false));
            field.setText("gibt es nicht");
            field.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false));
            assertFalse(tab.content().lookup(".terminal-search").isVisible());
            tab.openSearch();
            field.setText("zeile1");
            tab.content().lookupAll(".terminal-search .button").forEach(b -> ((javafx.scene.control.ButtonBase) b).fire());
            view().selectAll();
            view().clearSelection();
        });
        Fx.run(() -> view().requestFocus());
        key(KeyCode.ESCAPE, false, false);
        key(KeyCode.C, false, true);

        // Kuerzel fuer Befehle: zum vorigen, naechsten, Ausgabe kopieren, nochmal; dazu die Aktionen am Block
        Fx.run(() -> {
            tab.command("previous");
            tab.command("previous");
            tab.command("next");
            tab.command("previous");
            tab.command("copyOutput");
            assertThrows(IllegalArgumentException.class, () -> tab.command("gibt es nicht"));
        });
        Fx.run(() -> {
            try {
                // Block und Aktionen sind nur im Paket sichtbar
                var current = TerminalView.class.getDeclaredMethod("currentBlock");
                current.setAccessible(true);
                Object block = ((java.util.Optional<?>) current.invoke(view())).orElseThrow();
                Class<?> type = Class.forName("dev.gimbal.terminal.TerminalTab$BlockActions");
                var make = type.getDeclaredConstructor(TerminalTab.class);
                make.setAccessible(true);
                Object actions = make.newInstance(tab);
                for (String name : List.of("copyCommand", "showErrors")) {
                    var m = java.util.Arrays.stream(type.getDeclaredMethods()).filter(x -> x.getName().equals(name)).findFirst().orElseThrow();
                    m.setAccessible(true);
                    m.invoke(actions, block);
                }
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
        run("$null");
        Fx.run(() -> {
            tab.command("previous");
            tab.command("copyOutput"); // druckte nichts
            tab.command("again");
        });
        Fx.await("nochmal gelaufen", 30, () -> tab.isIdle());
        Fx.run(() -> tab.insertPath(dir.resolve("mit leerzeichen.txt")));
        Fx.await("Pfad eingefuegt", 10, () -> screen().contains("mit leerzeichen.txt"));
        key(KeyCode.ESCAPE, false, false);

        // Eingabe ueber das Eingabefenster des Systems: erst angezeigt, dann uebergeben
        Fx.run(() -> {
            view().requestFocus();
            view().fireEvent(new InputMethodEvent(InputMethodEvent.INPUT_METHOD_TEXT_CHANGED,
                    List.of(new InputMethodTextRun("にほ", javafx.scene.input.InputMethodHighlight.UNSELECTED_RAW)), "", 2));
            assertNotNull(view().getInputMethodRequests().getTextLocation(0));
            assertEquals(0, view().getInputMethodRequests().getLocationOffset(0, 0));
            view().getInputMethodRequests().cancelLatestCommittedText();
            view().fireEvent(new InputMethodEvent(InputMethodEvent.INPUT_METHOD_TEXT_CHANGED, List.of(), "日本", 0));
        });
        Fx.await("vom Eingabefenster", 10, () -> screen().contains("日"));
        key(KeyCode.ESCAPE, false, false);

        // Mehrere Zeilen einfuegen fragt nach; abgelehnt kommt nichts an
        Fx.run(() -> view().setConfirmPaste(text -> false));
        Fx.run(() -> view().paste("echo a\necho b\n"));
        Thread.sleep(300);
        assertFalse(screen().contains("echo b"));

        // Ein Programm, das die Maus selbst will: Rad, Klick und Bewegung gehen an das Programm
        run("[Console]::Write(\"$([char]27)[?1000h$([char]27)[?1003h\")");
        wheel(120, false);
        assertEquals(0, scrollOffset(), "das Rad gehoert dem Programm");
        click(cell(2, 2), MouseButton.PRIMARY, 1, false, false);
        mouse(MouseEvent.MOUSE_MOVED, cell(3, 3), MouseButton.NONE, 0, false, false);
        mouse(MouseEvent.MOUSE_PRESSED, cell(2, 2), MouseButton.MIDDLE, 1, false, false);
        mouse(MouseEvent.MOUSE_DRAGGED, cell(2, 4), MouseButton.MIDDLE, 1, false, false);
        mouse(MouseEvent.MOUSE_RELEASED, cell(2, 4), MouseButton.MIDDLE, 1, false, false);
        wheel(-120, false);
        wheel(120, true); // mit Umschalt scrollt Gimbal trotzdem selbst
        assertTrue(scrollOffset() > 0);
        key(KeyCode.PAGE_DOWN, true, false);
        key(KeyCode.PAGE_DOWN, true, false);
        key(KeyCode.PAGE_DOWN, true, false);
        Thread.sleep(300);
        key(KeyCode.C, false, true); // Strg+C ohne Auswahl bricht ab
        key(KeyCode.ESCAPE, false, false);
        run("[Console]::Write(\"$([char]27)[?1003l$([char]27)[?1000l\")");
        // Strg+Klick auf einen Ordner geht dorthin, auf "Datei.java:5" aus einem Stacktrace sucht Gimbal im Projekt
        Files.createDirectories(dir.resolve("unterordner"));
        Files.writeString(dir.resolve("Gesucht.java"), "class Gesucht {}\n");
        run("\"unterordner\"; \"at x.Gesucht(Gesucht.java:1)\"; \"nicht:da\"");
        click(cell(rowOf("unterordner"), colOf(rowOf("unterordner"), "unterordner") + 2), MouseButton.PRIMARY, 1, false, true);
        int trace = rowOf("(Gesucht.java:1)");
        click(cell(trace, colOf(trace, "Gesucht.java:1") + 2), MouseButton.PRIMARY, 1, false, true);
        Fx.await("im Projekt gefunden", 10, () -> app.active() instanceof dev.gimbal.editor.EditorTab e && e.file().endsWith("Gesucht.java"));
        Fx.run(() -> app.window.bringToFront(tab));

        // Ein langer Befehl, waehrend niemand hinsieht: eine Meldung, wenn er fertig ist
        Fx.run(() -> app.app.settings.update(s -> s.terminal.notifyAfterSeconds = 1));
        run("Start-Sleep -Seconds 2");
        Fx.run(() -> app.app.settings.update(s -> s.terminal.notifyAfterSeconds = 30));

        // Tasten ohne eigene Zeichen, etwa F5 und Pfeile, gehen kodiert an die Shell
        key(KeyCode.F5, false, false);
        key(KeyCode.UP, false, false);
        key(KeyCode.ESCAPE, false, false);
        Thread.sleep(300);
        TestApp.assertNoErrors();
    }
}
