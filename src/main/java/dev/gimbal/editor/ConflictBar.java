package dev.gimbal.editor;

import dev.gimbal.core.Async;
import dev.gimbal.core.TextChange;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.git.Conflicts;
import dev.gimbal.git.Conflicts.Choice;
import dev.gimbal.git.Conflicts.Place;
import dev.gimbal.git.GitService;
import dev.gimbal.git.GitStatus;
import dev.gimbal.ui.Ui;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import org.fxmisc.richtext.CodeArea;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Merge-Konflikte direkt im Editor: faerbt beide Seiten ein und zeigt oben eine Leiste zum Springen und Uebernehmen.
 * Sind alle weg, bietet sie an, die Datei fuer Git als geloest zu markieren.
 */
final class ConflictBar {
    private static final List<String> STYLES = List.of("conflict-marker", "conflict-ours-line", "conflict-base-line", "conflict-theirs-line");

    private final AppContext app;
    private final EditorTab tab;
    private final CodeArea area;
    private final Pane top;
    private final HBox bar = new HBox(6);
    private final Label text = Ui.label("");
    private final Button resolved;
    private final List<Button> choices;
    private final ChangeListener<GitStatus> status = (o, a, b) -> show();
    private List<Place> places = List.of();
    private Map<Integer, String> painted = Map.of();

    ConflictBar(AppContext app, EditorTab tab, CodeArea area, Pane top) {
        this.app = app;
        this.tab = tab;
        this.area = area;
        this.top = top;
        text.setMinWidth(0);
        HBox.setHgrow(text, Priority.ALWAYS);
        text.setMaxWidth(Double.MAX_VALUE);
        choices = List.of(
                Ui.iconButton("fth-chevron-up", "Previous conflict", () -> step(-1)),
                Ui.iconButton("fth-chevron-down", "Next conflict", () -> step(1)),
                button("Take ours", "Keep only our side of this conflict", () -> take(Choice.OURS)),
                button("Take theirs", "Keep only their side of this conflict", () -> take(Choice.THEIRS)),
                button("Take both", "Keep both sides, ours first", () -> take(Choice.BOTH)),
                button("Side by side", "Resolve all conflicts in their own view", () -> app.commands.run("git.resolve")));
        resolved = Ui.button("Mark as resolved", "fth-check", this::markResolved, "primary");
        bar.getChildren().add(text);
        bar.getChildren().addAll(choices);
        bar.getChildren().add(resolved);
        bar.getStyleClass().addAll("editor-banner", "conflict-hint");
        bar.setAlignment(Pos.CENTER_LEFT);
        app.git.statusProperty().addListener(status);
    }

    private static Button button(String title, String help, Runnable action) {
        Button b = Ui.button(title, null, action, "flat");
        b.setTooltip(Ui.tooltip(help));
        b.setFocusTraversable(false);
        b.setMinWidth(Button.USE_PREF_SIZE);
        return b;
    }

    /** @param next was in genau dem Text steht, den der Editor gerade zeigt */
    void update(List<Place> next) {
        places = next;
        paint();
        show();
    }

    private void paint() {
        Map<Integer, String> wanted = new HashMap<>();
        for (Place p : places) for (int line = p.first(); line <= p.last(); line++) wanted.put(line, style(p, line));
        if (wanted.isEmpty() && painted.isEmpty()) return;
        // Beim Tippen wandern Zeilen samt ihrer Farbe, deshalb zaehlt, was wirklich dasteht
        for (int line = 0; line < area.getParagraphs().size(); line++) {
            List<String> now = new ArrayList<>(area.getParagraph(line).getParagraphStyle());
            List<String> next = new ArrayList<>(now);
            next.removeAll(STYLES);
            String style = wanted.get(line);
            if (style != null) next.add(style);
            if (!next.equals(now)) area.setParagraphStyle(line, next);
        }
        painted = wanted;
    }

    private static String style(Place p, int line) {
        if (line == p.first() || line == p.base() || line == p.middle() || line == p.last()) return STYLES.get(0);
        if (line > p.middle()) return STYLES.get(3);
        return p.base() >= 0 && line > p.base() ? STYLES.get(2) : STYLES.get(1);
    }

    /** Git fuehrt diese Datei noch als Konflikt. */
    private boolean unmerged() {
        GitStatus s = app.git.status();
        return s != null && s.conflicts().stream().anyMatch(c -> s.root().resolve(c.path()).normalize().equals(tab.file()));
    }

    private void show() {
        boolean open = !places.isEmpty();
        if (!open && (!tab.loaded() || !unmerged())) {
            top.getChildren().remove(bar);
            return;
        }
        text.setText(open ? Texts.count(places.size(), "merge conflict", "merge conflicts") : "No conflict markers left.");
        for (Button b : choices) {
            b.setVisible(open);
            b.setManaged(open);
        }
        resolved.setVisible(!open);
        resolved.setManaged(!open);
        if (!top.getChildren().contains(bar)) top.getChildren().add(bar);
    }

    /** Der Konflikt am Cursor, sonst der naechste darunter, sonst der letzte. */
    private Place current() {
        int caret = area.getCurrentParagraph();
        return places.stream().filter(p -> p.last() >= caret).findFirst().orElse(places.get(places.size() - 1));
    }

    private void step(int by) {
        if (places.isEmpty()) return;
        int caret = area.getCurrentParagraph();
        Place next = by > 0 ? places.stream().filter(p -> p.first() > caret).findFirst().orElse(places.get(0))
                : places.stream().filter(p -> p.first() < caret).reduce((a, b) -> b).orElse(places.get(places.size() - 1));
        tab.goToLine(next.first() + 1);
    }

    private void take(Choice choice) {
        // Seit der letzten Pruefung kann getippt worden sein; dann zaehlt der Text von jetzt
        places = Conflicts.places(area.getText());
        if (places.isEmpty()) return;
        Place p = current();
        int from = area.getAbsolutePosition(p.first(), 0);
        int to = p.last() + 1 < area.getParagraphs().size() ? area.getAbsolutePosition(p.last() + 1, 0) : area.getLength();
        tab.change(List.of(new TextChange(from, to, Conflicts.apply(p.conflict(), choice))));
        update(Conflicts.places(area.getText()));
        if (!places.isEmpty()) tab.goToLine(current().first() + 1);
    }

    private void markResolved() {
        if (tab.modifiedProperty().get() && !tab.save()) return;
        GitStatus s = app.git.status();
        Path file = tab.file();
        if (s == null) return;
        Async.run(() -> {
            GitService.stage(s.root(), List.of(s.root().relativize(file).toString().replace('\\', '/')));
            return null;
        }, x -> {
            app.git.refresh();
            app.activity.note("Resolved the conflicts in " + Texts.name(file));
        }, t -> app.workspace().toast(Texts.message(t), Tone.ERROR));
    }

    void dispose() {
        app.git.statusProperty().removeListener(status);
    }
}
