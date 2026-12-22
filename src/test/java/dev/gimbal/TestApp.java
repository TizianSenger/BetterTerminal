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
                Thread.setDefaultUncaughtExceptionHandler((t, x) -> ERRORS.add(t.getName() + ": " + x + where(x)));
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

    /** Die erste Stelle in Gimbal, an der es passierte; ohne sie hilft die Meldung bei der Suche wenig. */
    private static String where(Throwable x) {
        for (StackTraceElement e : x.getStackTrace()) if (e.getClassName().startsWith("dev.gimbal.")) return " (at " + e + ")";
        return x.getStackTrace().length == 0 ? "" : " (at " + x.getStackTrace()[0] + ")";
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

    /**
     * Fuehrt etwas aus, das einen Dialog oeffnen kann, und beantwortet ihn wie ein Mensch: Text ins erste Feld, dann
     * bestaetigen (OK, Ja, Loeschen) oder abbrechen. Menues und andere Popups gehen zu.
     *
     * @param text null = nichts eintippen
     */
    /** Wartet auf den naechsten Dialog, der von selbst aufgeht, etwa nach dem Laden, und beantwortet ihn. */
    void answerNext(String text, boolean agree) throws Exception {
        Fx.await("Dialog", 20, () -> Window.getWindows().stream().anyMatch(w -> w != stage && w.isShowing() && w instanceof Stage s
                && s.getScene() != null && s.getScene().getRoot() instanceof javafx.scene.control.DialogPane));
        answering(() -> { }, text, agree);
    }

    void answering(Runnable action, String text, boolean agree) throws Exception {
        java.util.concurrent.CompletableFuture<Void> done = new java.util.concurrent.CompletableFuture<>();
        javafx.application.Platform.runLater(() -> {
            try {
                action.run();
                done.complete(null);
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        long end = System.nanoTime() + 20_000_000_000L;
        boolean once = true; // ein Dialog, der schon offen ist, kommt auch dran
        while (!done.isDone() || once) {
            once = false;
            if (System.nanoTime() > end) throw new AssertionError("Dialog nicht beantwortet");
            Thread.sleep(40);
            Fx.run(() -> {
                for (Window w : List.copyOf(Window.getWindows())) {
                    if (w == stage || !w.isShowing()) continue;
                    if (w instanceof javafx.stage.PopupWindow p) {
                        p.hide();
                    } else if (w instanceof Stage s && s.getScene() != null && s.getScene().getRoot() instanceof javafx.scene.control.DialogPane pane) {
                        if (text != null && pane.lookup(".text-field") instanceof javafx.scene.control.TextField field) field.setText(text);
                        List<javafx.scene.control.ButtonBar.ButtonData> wanted = agree
                                ? List.of(javafx.scene.control.ButtonBar.ButtonData.OK_DONE, javafx.scene.control.ButtonBar.ButtonData.YES,
                                        javafx.scene.control.ButtonBar.ButtonData.APPLY, javafx.scene.control.ButtonBar.ButtonData.OTHER)
                                : List.of(javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE, javafx.scene.control.ButtonBar.ButtonData.NO);
                        javafx.scene.control.Button chosen = null;
                        for (var data : wanted) {
                            for (var t : pane.getButtonTypes()) {
                                if (chosen == null && t.getButtonData() == data && pane.lookupButton(t) instanceof javafx.scene.control.Button b) chosen = b;
                            }
                        }
                        if (chosen != null) chosen.fire();
                        if (s.isShowing()) s.close();
                    }
                }
            });
        }
        done.get();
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
