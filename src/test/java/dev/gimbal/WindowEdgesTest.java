package dev.gimbal;

import dev.gimbal.editor.EditorTab;
import dev.gimbal.terminal.TerminalTab;
import dev.gimbal.ui.Native;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Die Raender des Hauptfensters: Hinweise, wenn ein Befehl gerade nichts tun kann, Tabs auf die andere Seite,
 * Dateien, die Gimbal nicht selbst oeffnet, das Menue eines Projekts in der Leiste und Vim-Tasten in Listen.
 */
class WindowEdgesTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp app;

    @BeforeAll
    static void start() throws Exception {
        app = TestApp.start(dir, "{\"version\":6}");
    }

    @AfterAll
    static void stop() throws Exception {
        Native.replace(null);
        app.close();
    }

    private static String toasts() {
        return TestApp.text(app.window.lookup(".toast-layer"));
    }

    private static void command(String id) throws Exception {
        Fx.run(() -> app.app.commands.run(id));
    }

    @Test
    void hintsWhenACommandCannotWork() throws Exception {
        app.reset();
        command("view.focusOther");
        Fx.await("nicht geteilt", 5, () -> toasts().contains("The view is not split"));
        command("view.moveOther");
        Fx.await("nur ein Tab", 5, () -> toasts().contains("Open a second tab first"));
        command("git.resolve");
        Fx.await("keine Datei", 5, () -> toasts().contains("Open a file with merge conflicts first"));

        Path plain = Files.writeString(dir.resolve("ohne.txt"), "nichts\n");
        Fx.run(() -> app.window.openFile(plain));
        Fx.await("offen", 10, () -> app.active() instanceof EditorTab);
        command("git.resolve");
        Fx.await("keine Konflikte", 5, () -> toasts().contains("has no merge conflicts"));
        Path conflict = Files.writeString(dir.resolve("streit.txt"), "<<<<<<< HEAD\na\n=======\nb\n>>>>>>> x\n");
        Fx.run(() -> app.window.openFile(conflict));
        Fx.await("Konfliktdatei", 10, () -> app.active() instanceof EditorTab e && e.file().equals(conflict));
        command("git.resolve");
        Fx.await("Ansicht zum Aufloesen", 10, () -> app.active() instanceof dev.gimbal.git.ConflictTab);

        // Ein Programm startet Gimbal nicht per Klick; ein Ordner wird gezeigt; eine fehlende Datei meldet sich
        Path program = Files.writeString(dir.resolve("werkzeug.exe"), "MZ");
        Fx.run(() -> app.window.openFile(program));
        Fx.await("kein Start", 5, () -> toasts().contains("doesn't start programs on click"));
        Fx.run(() -> app.window.openFile(dir.resolve("gibt-es-nicht.txt")));
        Fx.await("fehlt", 5, () -> toasts().contains("File not found"));
        Path folder = Files.createDirectories(dir.resolve("ordner"));
        app.reset();
        Fx.run(() -> app.window.openFile(folder));
        Fx.await("Ordner gezeigt", 10, () -> folder.equals(app.window.directoryProperty().get()));

        // Eine Adresse, die das System nicht oeffnen kann
        Native.replace(new Native.Answers() {
            public File save(javafx.stage.FileChooser c, Window w) { return null; }
            public File open(javafx.stage.FileChooser c, Window w) { return null; }
            public List<File> openMany(javafx.stage.FileChooser c, Window w) { return null; }
            public File folder(javafx.stage.DirectoryChooser c, Window w) { return null; }
            public void outside(String what, Native.Action system) throws Exception { throw new java.io.IOException("kein Browser"); }
        });
        Fx.run(() -> app.window.openUrl("https://example.com"));
        Fx.await("nicht geoeffnet", 5, () -> toasts().contains("Couldn't open https://example.com"));
        Native.replace(null);
        app.reset();
        TestApp.assertNoErrors();
    }

    @Test
    void tabsMoveBetweenTheSides() throws Exception {
        app.reset();
        Path a = Files.writeString(dir.resolve("links.txt"), "links\n");
        Path b = Files.writeString(dir.resolve("rechts.txt"), "rechts\n");
        Path c = Files.writeString(dir.resolve("dritte.txt"), "dritte\n");
        for (Path p : List.of(a, b, c)) Fx.run(() -> app.window.openFile(p));
        Fx.await("drei offen", 10, () -> app.window.tabs().stream().filter(EditorTab.class::isInstance).count() == 3);
        var tabC = Fx.get(() -> app.active());

        // Ohne Teilung: auf die andere Seite holt den zuletzt verdeckten Tab daneben
        command("view.moveOther");
        Fx.await("geteilt", 5, () -> app.window.besideTab().isPresent());
        command("view.focusOther");
        command("view.moveOther"); // tauschen
        command("view.focusOther");
        // Ein verdeckter Tab kommt in die Haelfte ohne Fokus
        var tabA = Fx.get(() -> app.window.tabs().stream().filter(t -> t instanceof EditorTab e && e.file().equals(a)).findFirst().orElseThrow());
        Fx.run(() -> {
            app.window.bringToFront(tabC);
            app.window.placeTab(tabA, 0);
            app.window.placeTab(tabA, 0); // schon dort: nur der Fokus
            app.window.placeTab(tabA, 1); // auf die andere Seite
        });
        Fx.run(() -> app.window.unsplit());
        Fx.run(() -> app.window.placeTab(tabA, 1)); // ungeteilt: teilt die Ansicht
        Fx.await("wieder geteilt", 5, () -> app.window.besideTab().isPresent());
        Fx.run(() -> app.window.unsplit());

        // Ziehen und Ablegen: ueber der rechten Haelfte, dann abbrechen; ueber nichts
        Fx.run(() -> {
            try {
                Class<?> drop = Class.forName("dev.gimbal.ui.MainWindow$TabDrop");
                var make = drop.getDeclaredConstructor(dev.gimbal.ui.MainWindow.class);
                make.setAccessible(true);
                Object target = make.newInstance(app.window);
                var split = app.window.lookup(".split-pane");
                var bounds = split.localToScene(split.getLayoutBounds());
                Method over = drop.getDeclaredMethod("over", dev.gimbal.ui.GimbalTab.class, double.class, double.class);
                Method cancel = drop.getDeclaredMethod("cancel");
                over.setAccessible(true);
                cancel.setAccessible(true);
                over.invoke(target, tabA, bounds.getMaxX() - 20, bounds.getMinY() + 40);
                over.invoke(target, tabA, -500.0, -500.0);
                cancel.invoke(target);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
        app.reset();
        TestApp.assertNoErrors();
    }

    @Test
    void projectMenuInTheRail() throws Exception {
        app.reset();
        Path project = Files.createDirectories(dir.resolve("projekt"));
        Files.createDirectories(project.resolve(".git"));
        Path file = Files.writeString(project.resolve("a.txt"), "a\n");
        Fx.run(() -> app.window.openFile(file));
        Fx.await("offen", 10, () -> app.active() instanceof EditorTab);
        Method menu = dev.gimbal.ui.MainWindow.class.getDeclaredMethod("spaceMenu", Path.class);
        menu.setAccessible(true);
        Path space = Fx.get(() -> app.window.activeSpace());
        ContextMenu m = Fx.get(() -> (ContextMenu) menu.invoke(app.window, space));
        List<String> items = m.getItems().stream().map(MenuItem::getText).filter(t -> t != null).toList();
        assertTrue(items.stream().anyMatch(t -> t.startsWith("Close all tabs of")), items.toString());
        Fx.run(() -> m.getItems().stream().filter(i -> i.getText() != null && i.getText().startsWith("Close all tabs")).findFirst().orElseThrow().fire());
        Fx.await("Tabs des Projekts zu", 10, () -> app.window.tabs().stream().noneMatch(t -> t instanceof EditorTab e && e.file().equals(file)));
        ContextMenu home = Fx.get(() -> (ContextMenu) menu.invoke(app.window, dev.gimbal.ui.Spaces.HOME));
        Fx.run(() -> home.getItems().stream().filter(i -> "New terminal here".equals(i.getText())).findFirst().orElseThrow().fire());
        Fx.await("Terminal", 10, () -> app.active() instanceof TerminalTab);

        // Ein fehlgeschlagener Befehl: das Menue bietet ihn an und kann ihn vergessen
        Fx.await("Prompt", 60, () -> ((TerminalTab) app.active()).isIdle());
        Fx.run(() -> ((TerminalTab) app.active()).changeDirectory(project));
        Fx.await("im Projekt", 30, () -> ((TerminalTab) app.active()).isIdle() && project.equals(app.window.activeSpace()));
        Fx.run(() -> ((TerminalTab) app.active()).run(shell -> "cmd.exe /c exit 3"));
        Fx.await("fehlgeschlagen", 30, () -> {
            try {
                return ((ContextMenu) menu.invoke(app.window, project)).getItems().stream().anyMatch(i -> i.getText() != null && i.getText().startsWith("Show failed"));
            } catch (ReflectiveOperationException e) {
                return false;
            }
        });
        ContextMenu failed = Fx.get(() -> (ContextMenu) menu.invoke(app.window, project));
        Fx.run(() -> failed.getItems().get(0).fire());
        Fx.run(() -> failed.getItems().get(1).fire());
        assertFalse(Fx.get(() -> ((ContextMenu) menu.invoke(app.window, project)).getItems().get(0).getText().startsWith("Show failed")));

        // Laeuft etwas im Terminal, bleibt es im Ordner; der Baum springt trotzdem
        Fx.run(() -> ((TerminalTab) app.active()).run(shell -> "Start-Sleep -Seconds 3"));
        Fx.await("laeuft", 10, () -> ((TerminalTab) app.active()).isRunningCommand());
        Fx.run(() -> app.window.navigateTo(dir));
        Fx.await("bleibt", 5, () -> TestApp.text(app.window.lookup(".toast-layer")).contains("it stays in its folder"));
        Fx.await("fertig", 30, () -> ((TerminalTab) app.active()).isIdle());
        app.reset();
        TestApp.assertNoErrors();
    }

    @Test
    void vimKeysMoveInLists() throws Exception {
        app.reset();
        Fx.run(() -> app.app.settings.update(s -> s.editor.vim = true));
        try {
            Fx.run(() -> app.window.navigateTo(dir));
            TreeView<?> tree = Fx.get(() -> (TreeView<?>) app.window.lookup(".tree-view"));
            Fx.await("Baum gefuellt", 10, () -> tree.getExpandedItemCount() > 2);
            Fx.run(() -> {
                tree.requestFocus();
                tree.getSelectionModel().select(0);
                tree.getFocusModel().focus(0);
            });
            for (KeyCode k : List.of(KeyCode.J, KeyCode.J, KeyCode.K, KeyCode.L, KeyCode.H, KeyCode.Q)) {
                Fx.run(() -> tree.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", k, false, false, false, false)));
            }
            Fx.run(() -> tree.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.G, true, false, false, false)));
            assertEquals(tree.getExpandedItemCount() - 1, (int) Fx.get(() -> tree.getFocusModel().getFocusedIndex()), "G springt ans Ende");
            Fx.run(() -> tree.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.G, false, false, false, false)));
            assertEquals(0, (int) Fx.get(() -> tree.getFocusModel().getFocusedIndex()), "g an den Anfang");
            Fx.run(() -> tree.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.J, false, true, false, false)));
        } finally {
            Fx.run(() -> app.app.settings.update(s -> s.editor.vim = false));
        }
        TestApp.assertNoErrors();
    }
}
