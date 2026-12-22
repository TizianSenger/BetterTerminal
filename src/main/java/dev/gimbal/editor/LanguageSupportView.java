package dev.gimbal.editor;

import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.lsp.JavaServer;
import dev.gimbal.lsp.LspService.Need;
import dev.gimbal.lsp.LspService.Support;
import dev.gimbal.lsp.LspSession;
import dev.gimbal.lsp.ServerSpec;
import dev.gimbal.ui.Ui;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import org.eclipse.lsp4j.DiagnosticSeverity;

import java.nio.file.Path;

/** Zeigt, wie es um die Sprachunterstuetzung einer Datei steht: Hinweisleiste oben, Zustand in der Statuszeile. */
final class LanguageSupportView {
    private final AppContext app;
    private final EditorIntelligence intelligence;
    private final Pane top;
    private final HBox banner = new HBox(10);
    private final Label problems = Ui.label("", "muted", "small", "status-link");
    private final Label state = Ui.label("", "muted", "small");
    private boolean dismissed;
    private boolean installing;

    LanguageSupportView(AppContext app, EditorIntelligence intelligence, Pane top) {
        this.app = app;
        this.intelligence = intelligence;
        this.top = top;
        banner.getStyleClass().add("editor-banner");
        banner.setAlignment(Pos.CENTER_LEFT);
        problems.setMinWidth(Label.USE_PREF_SIZE);
        state.setMinWidth(Label.USE_PREF_SIZE);
        problems.setOnMouseClicked(e -> app.commands.run("problems.toggle"));
        intelligence.setOnSupportChanged(this::update);
    }

    Label problems() { return problems; }
    Label state() { return state; }

    private void update() {
        int errors = intelligence.count(DiagnosticSeverity.Error);
        int warnings = intelligence.count(DiagnosticSeverity.Warning);
        show(problems, errors + warnings == 0 ? "" : Texts.count(errors, "error", "errors") + ", " + Texts.count(warnings, "warning", "warnings"));

        Support s = intelligence.support();
        LspSession.State now = s.need() == Need.RUNNING ? s.session().state() : null;
        show(state, now == LspSession.State.STARTING ? Texts.shorten(s.session().message(), 60) : "");

        if (now == LspSession.State.FAILED) {
            showBanner(s.spec().name() + " " + s.session().message() + ".", "Restart", app.lsp::restart);
        } else if (s.need() == Need.INSTALL && JavaServer.ID.equals(s.spec().id())) {
            boolean jdk = app.lsp.java().hasJdk();
            showBanner(jdk ? "Error checking, completion and renaming for Java. " + s.spec().installHint()
                    : "Java support needs a JDK, version " + JavaServer.MIN_JAVA + " or later.",
                    jdk ? "Set up" : null, this::installJava);
        } else if (s.need() == Need.INSTALL && !app.prefs().lsp.dismissed.contains(s.spec().id())) {
            showBanner("Error checking and completion for " + s.spec().name() + " are missing. Install with: "
                    + s.spec().installHint(), "Install in terminal", () -> installInTerminal(s.spec()));
        } else if (s.need() == Need.TRUST) {
            Path project = trustedAs(s.root());
            showBanner("Trust the project “" + Texts.name(project) + "”? Analyzing it may run its build scripts.",
                    "Trust", () -> app.lsp.trust(project));
        } else {
            hideBanner();
        }
    }

    /**
     * Wem man vertraut: dem Repository, in dem der Ordner liegt, denn danach fragt man sich als Mensch, und das Vertrauen
     * gilt dann fuer alles darin. Ohne Repository, oder ist es etwa der ganze Benutzerordner, der Ordner selbst.
     */
    static Path trustedAs(Path root) {
        return dev.gimbal.git.GitService.findRoot(root).filter(r -> !dev.gimbal.core.PathUtil.neverAProject(r)).orElse(root);
    }

    private static void show(Label l, String text) {
        l.setText(text);
        l.setManaged(!text.isEmpty());
    }

    private void showBanner(String text, String button, Runnable action) {
        if (dismissed || installing) return;
        Label l = Ui.label(text, "wrap");
        l.setMinWidth(0);
        l.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(l, Priority.ALWAYS);
        banner.getChildren().setAll(l);
        if (button != null) {
            Button b = Ui.button(button, null, action, "primary");
            b.setMinWidth(Button.USE_PREF_SIZE);
            banner.getChildren().add(b);
        }
        banner.getChildren().add(Ui.iconButton("fth-x", "Dismiss", this::dismiss));
        if (!top.getChildren().contains(banner)) top.getChildren().add(0, banner);
    }

    private void hideBanner() {
        if (!installing) top.getChildren().remove(banner);
    }

    /** Wer einen fehlenden Server wegklickt, will nicht bei jeder Datei wieder gefragt werden. */
    private void dismiss() {
        dismissed = true;
        hideBanner();
        Support s = intelligence.support();
        if (s.need() == Need.INSTALL && !JavaServer.ID.equals(s.spec().id())) {
            app.settings.update(x -> x.lsp.dismissed.add(s.spec().id()));
        }
    }

    /** Sichtbar im Terminal, damit klar ist, was installiert wird. Danach erkennt der Editor den Server von selbst. */
    private void installInTerminal(ServerSpec spec) {
        app.workspace().runInTerminal(Path.of(System.getProperty("user.home")), shell -> spec.installHint());
    }

    private void installJava() {
        installing = true;
        Label l = Ui.label("Downloading Java support …");
        ProgressBar bar = new ProgressBar(0);
        bar.setPrefWidth(180);
        banner.getChildren().setAll(l, bar);
        Async.run(() -> {
            app.lsp.java().install(p -> Platform.runLater(() -> {
                bar.setProgress(p);
                if (p >= 1) l.setText("Unpacking Java support …");
            }));
            return null;
        }, x -> {
            installing = false;
            hideBanner();
            app.lsp.restart();
        }, t -> {
            installing = false;
            app.workspace().toast("Setup failed: " + Texts.message(t), Tone.ERROR);
            update();
        });
    }
}
