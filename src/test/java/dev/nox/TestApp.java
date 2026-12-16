package dev.nox;

import dev.nox.ext.AppContext;
import dev.nox.home.HomeTab;
import dev.nox.ui.MainWindow;
import dev.nox.ui.NoxTab;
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
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/** Die echte App mit leerem Profil, zum Bedienen aus Tests. */
final class TestApp {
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
        System.setProperty("nox.home", home.toString());
        try {
            return Fx.get(() -> {
                NoxApp nox = new NoxApp();
                Stage stage = new Stage();
                nox.start(stage);
                return new TestApp(stage, nox.window, nox.app);
            });
        } finally {
            System.clearProperty("nox.home");
        }
    }

    void close() throws Exception {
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
        Fx.run(() -> {
            app.commands.run("home.open");
            for (NoxTab t : window.tabs()) {
                if (t instanceof HomeTab) continue;
                if (t instanceof dev.nox.editor.EditorTab e && e.modifiedProperty().get()) e.save();
                window.closeTab(t);
            }
        });
    }

    NoxTab active() {
        return window.activeTabProperty().get();
    }

    CodeArea code() {
        return (CodeArea) active().content().lookup(".code-area");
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
