package dev.gimbal.git;

import dev.gimbal.core.Async;
import dev.gimbal.core.TextFile;
import dev.gimbal.core.Texts;
import dev.gimbal.editor.EditorTab;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.git.Conflicts.Choice;
import dev.gimbal.git.Conflicts.Conflict;
import dev.gimbal.git.Conflicts.Part;
import dev.gimbal.ui.GimbalTab;
import dev.gimbal.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Merge-Konflikte einer Datei aufloesen: je Konflikt beide Seiten nebeneinander und ein Klick fuer die gewuenschte.
 * Am Ende wird die Datei gespeichert und fuer Git als geloest markiert ({@code git add}). Wer lieber von Hand
 * mischt, oeffnet die Datei im Editor; die Marken stehen dort, bis man sie entfernt.
 */
public final class ConflictTab extends GimbalTab {
    /** So viele Zeilen davor und danach zeigen, wo der Konflikt steht. */
    static final int CONTEXT = 3;

    private final AppContext app;
    private final Path root;
    private final Path file;
    private final BorderPane pane = new BorderPane();
    private final VBox cards = new VBox(14);
    private final Label progress = Ui.label("", "muted");
    private final Button save;
    private TextFile source;
    private List<Part> parts = List.of();
    private final List<Choice> choices = new ArrayList<>();

    public ConflictTab(AppContext app, Path root, Path file) {
        super(Texts.name(file) + " (conflicts)", "fth-git-merge");
        this.app = app;
        this.root = root;
        this.file = file;
        tooltipProperty().set("Merge conflicts in " + file);
        cards.getStyleClass().add("conflict-cards");
        ScrollPane scroll = new ScrollPane(cards);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("conflict-scroll");
        save = Ui.button("Save and mark resolved", "fth-check", this::saveAndMark, "primary");
        HBox bar = new HBox(8,
                Ui.button("Take all ours", null, () -> chooseAll(Choice.OURS), "flat"),
                Ui.button("Take all theirs", null, () -> chooseAll(Choice.THEIRS), "flat"),
                Ui.spacer(), progress,
                Ui.button("Open in editor", "fth-edit-3", this::openInEditor, "flat"), save);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("conflict-bar");
        pane.setCenter(scroll);
        pane.setBottom(bar);
        pane.getStyleClass().add("conflict-tab");
        load();
    }

    private void load() {
        Async.run(() -> TextFile.load(file), t -> {
            source = t;
            parts = Conflicts.parse(t.text());
            choices.clear();
            for (int i = 0; i < Conflicts.conflicts(parts).size(); i++) choices.add(null);
            show();
        }, e -> {
            cards.getChildren().setAll(Ui.label("Can't read " + Texts.name(file) + ": " + Texts.message(e), "muted", "wrap"));
            save.setDisable(true);
        });
    }

    private void show() {
        cards.getChildren().clear();
        List<Conflict> all = Conflicts.conflicts(parts);
        if (all.isEmpty()) {
            Label done = Ui.label("No conflict markers left in " + Texts.name(file) + ".", "empty-title");
            Label hint = Ui.label("If Git still lists the file as conflicted, mark it as resolved.", "muted", "wrap");
            cards.getChildren().add(new VBox(8, done, hint));
        }
        int n = 0;
        for (int i = 0; i < parts.size(); i++) {
            if (!(parts.get(i) instanceof Conflict c)) continue;
            cards.getChildren().add(card(n, all.size(), c, before(i), after(i)));
            n++;
        }
        long open = choices.stream().filter(x -> x == null).count();
        progress.setText(all.isEmpty() ? "" : (all.size() - open) + " of " + all.size() + " resolved");
        save.setText(open == 0 ? "Save and mark resolved" : "Save (" + open + " still open)");
    }

    /** Die letzten Zeilen vor dem Konflikt. */
    private String before(int index) {
        if (index == 0 || !(parts.get(index - 1) instanceof Conflicts.Text t)) return "";
        List<String> lines = t.text().lines().toList();
        return String.join("\n", lines.subList(Math.max(0, lines.size() - CONTEXT), lines.size()));
    }

    private String after(int index) {
        if (index + 1 >= parts.size() || !(parts.get(index + 1) instanceof Conflicts.Text t)) return "";
        List<String> lines = t.text().lines().toList();
        return String.join("\n", lines.subList(0, Math.min(CONTEXT, lines.size())));
    }

    private Node card(int n, int total, Conflict c, String before, String after) {
        Choice chosen = choices.get(n);
        Label title = Ui.label("Conflict " + (n + 1) + " of " + total, "conflict-title");
        VBox card = new VBox(8, title);
        card.getStyleClass().add("conflict-card");
        if (chosen != null) card.getStyleClass().add("resolved");
        if (!before.isEmpty()) card.getChildren().add(code(before, "conflict-context"));
        if (chosen == null) {
            HBox sides = new HBox(10, side("Ours: " + label(c.oursLabel(), "current branch"), c.ours(), "conflict-ours"),
                    side("Theirs: " + label(c.theirsLabel(), "incoming"), c.theirs(), "conflict-theirs"));
            sides.getChildren().forEach(x -> HBox.setHgrow(x, Priority.ALWAYS));
            card.getChildren().add(sides);
            if (c.base() != null) card.getChildren().add(side("Common base", c.base(), "conflict-base"));
            HBox buttons = new HBox(6,
                    Ui.button("Take ours", null, () -> choose(n, Choice.OURS), "flat"),
                    Ui.button("Take theirs", null, () -> choose(n, Choice.THEIRS), "flat"),
                    Ui.button("Take both", null, () -> choose(n, Choice.BOTH), "flat"),
                    Ui.button("Both, theirs first", null, () -> choose(n, Choice.BOTH_THEIRS_FIRST), "flat"));
            if (c.base() != null) buttons.getChildren().add(Ui.button("Take base", null, () -> choose(n, Choice.BASE), "flat"));
            card.getChildren().add(buttons);
        } else {
            card.getChildren().add(side("Result: " + describe(chosen), Conflicts.apply(c, chosen), "conflict-result"));
            card.getChildren().add(Ui.button("Change", "fth-rotate-ccw", () -> choose(n, null), "flat"));
        }
        if (!after.isEmpty()) card.getChildren().add(code(after, "conflict-context"));
        return card;
    }

    private static String label(String label, String fallback) {
        return label.isBlank() ? fallback : label;
    }

    static String describe(Choice c) {
        return switch (c) {
            case OURS -> "ours";
            case THEIRS -> "theirs";
            case BOTH -> "both, ours first";
            case BOTH_THEIRS_FIRST -> "both, theirs first";
            case BASE -> "common base";
        };
    }

    private static Node side(String heading, String text, String style) {
        Label h = Ui.label(heading, "conflict-side-title");
        Node body = code(text.isEmpty() ? "(nothing)" : text.stripTrailing(), style);
        VBox box = new VBox(4, h, body);
        box.setMinWidth(0);
        box.setMaxWidth(Double.MAX_VALUE);
        return box;
    }

    private static Node code(String text, String style) {
        Label l = new Label(text);
        l.getStyleClass().addAll("conflict-code", style);
        l.setMaxWidth(Double.MAX_VALUE);
        l.setWrapText(false);
        l.setMnemonicParsing(false);
        return l;
    }

    void choose(int n, Choice c) {
        choices.set(n, c);
        show();
    }

    void chooseAll(Choice c) {
        for (int i = 0; i < choices.size(); i++) if (choices.get(i) == null) choices.set(i, c);
        show();
    }

    /** Fuer Tests: wie viele Konflikte noch offen sind. */
    public long open() {
        return choices.stream().filter(x -> x == null).count();
    }

    /** Fuer Tests: einen Konflikt wie per Klick aufloesen. */
    public void resolve(int n, Choice c) {
        choose(n, c);
    }

    private void saveAndMark() {
        if (source == null) return;
        String text = Conflicts.resolve(parts, choices);
        boolean done = open() == 0;
        // Gespeichert wird auch Halbfertiges: Die offenen Konflikte behalten ihre Marken
        Async.run(() -> {
            TextFile saved = source.save(file, text);
            if (done) GitService.stage(root, List.of(root.relativize(file).toString().replace('\\', '/')));
            return saved;
        }, saved -> {
            source = saved;
            app.git.refresh();
            if (done) {
                app.activity.note("Resolved the conflicts in " + Texts.name(file));
                app.workspace().closeTab(this);
            } else {
                app.workspace().toast("Saved. " + open() + " conflicts are still open.", Tone.INFO);
            }
        }, e -> app.workspace().toast("Saving failed: " + Texts.message(e), Tone.ERROR));
    }

    private void openInEditor() {
        app.workspace().openTab(new EditorTab(app, file));
    }

    @Override
    public Node content() {
        return pane;
    }

    @Override
    public String key() {
        return "conflicts:" + file.toAbsolutePath().normalize();
    }

    @Override
    public Optional<Path> directory() {
        return Optional.ofNullable(file.getParent());
    }

    @Override
    public void reloadIfChanged() {
        // Bewusst nicht: Die Auswahl der Seiten ginge sonst verloren
    }
}
