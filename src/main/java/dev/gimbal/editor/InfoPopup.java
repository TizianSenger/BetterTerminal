package dev.gimbal.editor;

import dev.gimbal.ui.Ui;
import javafx.animation.PauseTransition;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.util.Duration;
import org.eclipse.lsp4j.Hover;

import java.util.List;
import java.util.stream.Collectors;

/** Kleines Fenster am Text: Fehlermeldung, Signatur oder Dokumentation. */
final class InfoPopup {
    private static final int MAX_DOC = 2500;

    private final Popup popup = new Popup();
    private final VBox box = new VBox(8);
    private final PauseTransition hideDelay = new PauseTransition(Duration.millis(250));

    InfoPopup() {
        box.getStyleClass().add("info-popup");
        box.setMaxWidth(600);
        popup.getContent().add(box);
        popup.setAutoHide(true);
        popup.setConsumeAutoHidingEvents(false);
        // Mit der Maus ins Fenster fahren haelt es offen, z. B. um zu scrollen oder "Beheben" zu klicken.
        box.setOnMouseEntered(e -> hideDelay.stop());
        box.setOnMouseExited(e -> hideSoon());
        hideDelay.setOnFinished(e -> popup.hide());
    }

    boolean isShowing() { return popup.isShowing(); }

    void hide() { popup.hide(); }

    void hideSoon() { hideDelay.playFromStart(); }

    void show(Node owner, Point2D screen, List<String> problems, String documentation, Runnable fix) {
        hideDelay.stop();
        box.getChildren().clear();
        for (String p : problems) {
            Label l = Ui.label(p, "problem-text", "wrap");
            l.setMaxWidth(560);
            box.getChildren().add(l);
        }
        if (fix != null) {
            Hyperlink h = new Hyperlink("Fix … (Alt+Enter)");
            h.setOnAction(e -> fix.run());
            box.getChildren().add(h);
        }
        if (!documentation.isBlank()) {
            VBox doc = new VBox(6);
            render(documentation, doc);
            ScrollPane scroll = new ScrollPane(doc);
            scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            scroll.setMaxHeight(300);
            box.getChildren().add(scroll);
        }
        popup.show(owner, screen.getX() + 2, screen.getY() + 14);
    }

    void showAbove(Node owner, Bounds caret, String code) {
        hideDelay.stop();
        box.getChildren().setAll(Ui.label(code, "code-text"));
        popup.show(owner, caret.getMinX(), caret.getMinY() - 40);
        popup.setY(caret.getMinY() - popup.getHeight() - 4);
    }

    static String text(Hover h) {
        if (h == null || h.getContents() == null) return "";
        if (h.getContents().isRight()) return h.getContents().getRight().getValue();
        return h.getContents().getLeft().stream()
                .map(e -> e.isLeft() ? e.getLeft() : "```\n" + e.getRight().getValue() + "\n```").collect(Collectors.joining("\n\n"));
    }

    /** Das Noetigste von Markdown: Codebloecke in Festbreite, der Rest als Fliesstext ohne Auszeichnung. */
    private static void render(String markdown, VBox target) {
        String text = markdown.length() > MAX_DOC ? markdown.substring(0, MAX_DOC) + " …" : markdown;
        String[] parts = text.split("```");
        for (int i = 0; i < parts.length; i++) {
            boolean code = i % 2 != 0;
            String p = code ? parts[i].replaceFirst("^\\w*\\n", "").strip() : plain(parts[i]);
            if (p.isBlank()) continue;
            Label l = Ui.label(p, code ? "code-text" : "doc-text", "wrap");
            l.setMaxWidth(560);
            target.getChildren().add(l);
        }
    }

    static String plain(String markdown) {
        return markdown.replaceAll("!?\\[([^\\]]*)\\]\\([^)]*\\)", "$1")
                .replaceAll("(?m)^\\s*[*+-] ", "• ").replaceAll("\\*\\*|__|`", "").replaceAll("(?m)^#+ ", "")
                .replaceAll("\\\\([\\[\\]<>*_#])", "$1").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&amp;", "&").replaceAll("\n{3,}", "\n\n").strip();
    }
}
