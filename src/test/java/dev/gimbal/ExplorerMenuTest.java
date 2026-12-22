package dev.gimbal;

import dev.gimbal.ui.Native;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TreeCell;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Das Menue der rechten Maustaste im Explorer: jeder Eintrag einmal, mit beantworteten Rueckfragen. */
class ExplorerMenuTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp app;
    private static final List<String> outside = new CopyOnWriteArrayList<>();

    @BeforeAll
    static void start() throws Exception {
        app = TestApp.start(dir, "{\"version\":6}");
        Native.replace(new Native.Answers() {
            public File save(javafx.stage.FileChooser c, Window w) { return null; }
            public File open(javafx.stage.FileChooser c, Window w) { return null; }
            public List<File> openMany(javafx.stage.FileChooser c, Window w) { return null; }
            public File folder(javafx.stage.DirectoryChooser c, Window w) { return null; }
            public void outside(String what, Native.Action system) { outside.add(what); }
        });
    }

    @AfterAll
    static void stop() throws Exception {
        Native.replace(null);
        app.close();
    }

    private static String toasts() {
        return TestApp.text(app.window.lookup(".toast-layer"));
    }

    /** Die Zeile im Baum mit diesem Namen. */
    private static TreeCell<?> cell(String name) throws Exception {
        AtomicReference<TreeCell<?>> found = new AtomicReference<>();
        Fx.await("Zeile " + name, 10, () -> {
            app.window.lookupAll(".tree-cell").stream().filter(n -> n instanceof TreeCell<?> c && !c.isEmpty() && c.getItem() instanceof Path p
                    && p.getFileName() != null && p.getFileName().toString().equals(name)).findFirst().ifPresent(n -> found.set((TreeCell<?>) n));
            return found.get() != null;
        });
        return found.get();
    }

    /** Rechtsklick auf die Zeile; das Menue, das dabei aufgeht. */
    private static ContextMenu menu(String name) throws Exception {
        TreeCell<?> c = cell(name);
        Fx.run(() -> {
            var b = c.localToScreen(c.getLayoutBounds());
            c.fireEvent(new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 5, 5, b.getMinX() + 5, b.getMinY() + 5, false, null));
        });
        AtomicReference<ContextMenu> seen = new AtomicReference<>();
        Fx.await("Menue", 10, () -> {
            Window.getWindows().stream().filter(w -> w instanceof ContextMenu m && m.isShowing()).findFirst().ifPresent(w -> seen.set((ContextMenu) w));
            return seen.get() != null;
        });
        ContextMenu m = seen.get();
        Fx.run(m::hide);
        return m;
    }

    private static MenuItem item(ContextMenu m, String text) {
        return m.getItems().stream().filter(i -> text.equals(i.getText())).findFirst()
                .orElseThrow(() -> new AssertionError(text + " fehlt: " + m.getItems().stream().map(MenuItem::getText).toList()));
    }

    @Test
    void everyEntryOfTheMenu() throws Exception {
        Path folder = Files.createDirectories(dir.resolve("ordner"));
        Path file = Files.writeString(folder.resolve("datei.txt"), "inhalt\n");
        app.reset();
        Fx.run(() -> app.window.navigateTo(folder));

        // Neue Datei, neuer Ordner, dann einer, den es schon gibt
        ContextMenu m = menu("datei.txt");
        app.answering(() -> item(m, "New file …").fire(), "neu.txt", true);
        Fx.await("Datei angelegt", 10, () -> Files.isRegularFile(folder.resolve("neu.txt")));
        app.answering(() -> item(m, "New folder …").fire(), "unter", true);
        Fx.await("Ordner angelegt", 10, () -> Files.isDirectory(folder.resolve("unter")));
        app.answering(() -> item(m, "New folder …").fire(), "unter", true);
        Fx.await("gibt es schon", 10, () -> toasts().contains("Creating failed") || toasts().contains("exists"));

        // Umbenennen, Pfad kopieren, im Dateimanager zeigen, ins Terminal einfuegen, neues Terminal
        ContextMenu m2 = menu("neu.txt");
        app.answering(() -> item(m2, "Rename …").fire(), "umbenannt.txt", true);
        Fx.await("umbenannt", 10, () -> Files.isRegularFile(folder.resolve("umbenannt.txt")) && !Files.exists(folder.resolve("neu.txt")));
        ContextMenu m3 = menu("datei.txt");
        Fx.run(() -> item(m3, "Copy path").fire());
        assertEquals(file.toString(), Fx.get(() -> javafx.scene.input.Clipboard.getSystemClipboard().getString()));
        Fx.run(() -> item(m3, "Show in file manager").fire());
        Fx.await("im Dateimanager", 10, () -> outside.contains(file.toString()));
        Fx.run(() -> item(m3, "Insert path into terminal").fire()); // noch kein Terminal: nichts
        Fx.run(() -> item(m3, "Open").fire());
        Fx.await("offen", 10, () -> app.active() instanceof dev.gimbal.editor.EditorTab e && e.file().equals(file));
        Fx.run(() -> item(m3, "New terminal here").fire());
        Fx.await("Terminal", 10, () -> app.active() instanceof dev.gimbal.terminal.TerminalTab);
        Fx.await("bereit", 60, () -> ((dev.gimbal.terminal.TerminalTab) app.active()).isIdle());
        ContextMenu m4 = menu("datei.txt");
        Fx.run(() -> item(m4, "Insert path into terminal").fire());
        Fx.await("Pfad im Terminal", 10, () -> ((dev.gimbal.terminal.TerminalTab) app.active()).view().session().buffer().getScreenLines().contains("datei.txt"));

        // Ordner: "Go here"; Loeschen erst abgebrochen, dann bestaetigt
        ContextMenu m5 = menu("unter");
        Fx.run(() -> item(m5, "Go here").fire());
        app.reset();
        Fx.run(() -> app.window.navigateTo(folder));
        ContextMenu m6 = menu("umbenannt.txt");
        app.answering(() -> item(m6, "Move to recycle bin").fire(), null, false);
        assertTrue(Files.exists(folder.resolve("umbenannt.txt")), "abgebrochen");
        app.answering(() -> item(m6, "Move to recycle bin").fire(), null, true);
        Fx.await("geloescht", 20, () -> !Files.exists(folder.resolve("umbenannt.txt")));

        // Doppelklick oeffnet
        TreeCell<?> c = cell("datei.txt");
        Fx.run(() -> c.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 2,
                false, false, false, false, false, false, false, false, false, true, null)));
        Fx.await("per Doppelklick offen", 10, () -> app.active() instanceof dev.gimbal.editor.EditorTab e && e.file().equals(file));
        app.reset();
        TestApp.assertNoErrors();
    }
}
