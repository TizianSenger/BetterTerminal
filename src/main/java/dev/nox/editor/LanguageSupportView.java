package dev.nox.editor;

import dev.nox.core.Async;
import dev.nox.core.Texts;
import dev.nox.ext.AppContext;
import dev.nox.ext.Workspace.Tone;
import dev.nox.lsp.JavaServer;
import dev.nox.lsp.LspService.Need;
import dev.nox.lsp.LspService.Support;
import dev.nox.lsp.LspSession;
import dev.nox.lsp.ServerSpec;
import dev.nox.ui.Ui;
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
        show(problems, errors + warnings == 0 ? "" : errors + " Fehler, " + Texts.count(warnings, "Warnung", "Warnungen"));

        Support s = intelligence.support();
        LspSession.State now = s.need() == Need.RUNNING ? s.session().state() : null;
        show(state, now == LspSession.State.STARTING ? Texts.shorten(s.session().message(), 60) : "");

        if (now == LspSession.State.FAILED) {
            showBanner(s.spec().name() + " " + s.session().message() + ".", "Neu starten", app.lsp::restart);
        } else if (s.need() == Need.INSTALL && s.spec().id().equals(JavaServer.ID)) {
            boolean jdk = app.lsp.java().hasJdk();
            showBanner(jdk ? "Fehlererkennung, Vervollständigung und Umbenennen für Java. " + s.spec().installHint()
                    : "Für die Java-Unterstützung wird ein JDK ab Version " + JavaServer.MIN_JAVA + " gebraucht.",
                    jdk ? "Einrichten" : null, this::installJava);
        } else if (s.need() == Need.INSTALL && !app.prefs().lsp.dismissed.contains(s.spec().id())) {
            showBanner("Fehlererkennung und Vervollständigung für " + s.spec().name() + " fehlen noch. Installieren mit: "
                    + s.spec().installHint(), "Im Terminal installieren", () -> installInTerminal(s.spec()));
        } else if (s.need() == Need.TRUST) {
            showBanner("Dem Projekt „" + Texts.name(s.root()) + "“ vertrauen? Beim Analysieren können seine Build-Skripte ausgeführt werden.",
                    "Vertrauen", () -> app.lsp.trust(s.root()));
        } else {
            hideBanner();
        }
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
        banner.getChildren().add(Ui.iconButton("fth-x", "Ausblenden", this::dismiss));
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
        if (s.need() == Need.INSTALL && !s.spec().id().equals(JavaServer.ID)) {
            app.settings.update(x -> x.lsp.dismissed.add(s.spec().id()));
        }
    }

    /** Sichtbar im Terminal, damit klar ist, was installiert wird. Danach erkennt der Editor den Server von selbst. */
    private void installInTerminal(ServerSpec spec) {
        app.workspace().runInTerminal(Path.of(System.getProperty("user.home")), shell -> spec.installHint());
    }

    private void installJava() {
        installing = true;
        Label l = Ui.label("Java-Unterstützung wird geladen …");
        ProgressBar bar = new ProgressBar(0);
        bar.setPrefWidth(180);
        banner.getChildren().setAll(l, bar);
        Async.run(() -> {
            app.lsp.java().install(p -> Platform.runLater(() -> {
                bar.setProgress(p);
                if (p >= 1) l.setText("Java-Unterstützung wird entpackt …");
            }));
            return null;
        }, x -> {
            installing = false;
            hideBanner();
            app.lsp.restart();
        }, t -> {
            installing = false;
            app.workspace().toast("Einrichten fehlgeschlagen: " + Texts.message(t), Tone.ERROR);
            update();
        });
    }
}
