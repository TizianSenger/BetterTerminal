package dev.gimbal;

import dev.gimbal.ext.AppContext;
import dev.gimbal.home.HomeTab;
import dev.gimbal.ui.MainWindow;
import dev.gimbal.ui.GimbalTab;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.fxmisc.richtext.CodeArea;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.Optional;
import java.util.stream.Collectors;

/** Die echte App mit leerem Profil, zum Bedienen aus Tests. */
final class TestApp {
    private static final List<String> ERRORS = new CopyOnWriteArrayList<>();

    final Stage stage;
    final MainWindow window;
    final AppContext app;

    private TestApp(Stage stage, MainWindow window, AppContext app) {
        this.stage = stage;
        this.window = window;
        this.app = app;
    }

    /** @param settings Inhalt der settings.json */
    static TestApp start(Path dir, String settings) throws Exception {
        Path home = Files.createDirectories(dir.resolve("profil"));
        Files.writeString(home.resolve("settings.json"), settings);
        System.setProperty("gimbal.home", home.toString());
        try {
            return Fx.get(() -> {
                GimbalApp gimbal = new GimbalApp();
                Stage stage = new Stage();
                gimbal.start(stage);
                // Fehler in Ereignissen landen sonst nur im Log, und der Test merkt nichts.
                Thread.setDefaultUncaughtExceptionHandler((t, x) -> ERRORS.add(t.getName() + ": " + x));
                return new TestApp(stage, gimbal.window, gimbal.app);
            });
        } finally {
            System.clearProperty("gimbal.home");
        }
    }

    void close() throws Exception {
        assertNoErrors();
        Fx.run(() -> {
            app.git.stop();
            window.shutdown();
            app.lsp.shutdown();
            app.prompt.stop();
            stage.hide();
        });
    }

    /** Alle Tabs bis auf die Startseite schliessen, ohne nach Ungespeichertem zu fragen. */
    void reset() throws Exception {
        assertNoErrors();
        // Ist ein Programm gerade erst fertig, kommt der Prompt noch; ein Terminal, das noch arbeitet, fragte beim Schliessen nach
        for (int i = 0; i < 100 && Fx.get(() -> window.tabs().stream().anyMatch(t -> t instanceof dev.gimbal.terminal.TerminalTab term && term.isRunningCommand())); i++) {
            Thread.sleep(100);
        }
        Fx.run(() -> {
            window.unsplit();
            app.commands.run("home.open");
            for (GimbalTab t : window.tabs()) {
                if (t instanceof HomeTab) continue;
                if (t instanceof dev.gimbal.editor.EditorTab e && e.modifiedProperty().get()) e.save();
                window.closeTab(t);
            }
        });
    }

    /** Schlaegt fehl, wenn seit dem letzten Aufruf irgendwo in der App eine Ausnahme durchgerutscht ist. */
    static void assertNoErrors() {
        List<String> seen = List.copyOf(ERRORS);
        ERRORS.clear();
        if (!seen.isEmpty()) throw new AssertionError("Unerwartete Fehler in der App: " + seen);
    }

    GimbalTab active() {
        return window.activeTabProperty().get();
    }

    CodeArea code() {
        return (CodeArea) active().content().lookup(".code-area");
    }

    static void mouse(Node n, javafx.event.EventType<javafx.scene.input.MouseEvent> type, double sceneX, double sceneY) {
        n.fireEvent(new javafx.scene.input.MouseEvent(type, sceneX, sceneY, sceneX, sceneY, javafx.scene.input.MouseButton.PRIMARY, 1,
                false, false, false, false, true, false, false, false, false, true, null));
    }

    void press(KeyCode key, boolean ctrl) {
        code().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, ctrl, false, false));
    }

    /** Element in einem offenen Popup, z. B. die Vorschlagsliste. */
    Optional<Node> popup(String selector) {
        return Window.getWindows().stream().filter(w -> w != stage && w.isShowing() && w.getScene() != null)
                .map(w -> w.getScene().getRoot().lookup(selector)).filter(Objects::nonNull).findFirst();
    }

    /** Aller sichtbare Text unterhalb eines Elements. */
    static String text(Node root) {
        if (root instanceof Text t) return t.getText() + " ";
        if (!(root instanceof Parent p)) return "";
        return p.getChildrenUnmodifiable().stream().map(TestApp::text).collect(Collectors.joining());
    }
}
