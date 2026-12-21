package dev.gimbal.git;

import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.git.GitService.Commit;
import dev.gimbal.git.GitService.Step;
import dev.gimbal.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Consumer;

/**
 * Der Teil des Git-Panels fuer die Arbeit mit anderen Branches: Rebase, einzelne Commits uebernehmen und alles, was
 * dabei mittendrin anhalten kann.
 */
final class BranchWork {
    private static final int MOST_BRANCHES = 25;
    private static final int MOST_COMMITS = 50;

    /** Fuehrt eine Git-Aktion im Hintergrund aus und meldet, wie sie ausging. */
    @FunctionalInterface
    interface Runner {
        void act(GitPanel.GitAction action, String success);
    }

    private final AppContext app;
    private final Runner runner;
    /** Commits eines anderen Branches zum Uebernehmen; leer, solange keiner gewaehlt ist. */
    private final VBox picking = new VBox();
    private String pickFrom;
    private GitStatus shown;

    BranchWork(AppContext app, Runner runner) {
        this.app = app;
        this.runner = runner;
        picking.getStyleClass().add("git-picking");
        picking.managedProperty().bind(picking.visibleProperty());
        picking.setVisible(false);
    }

    Node picking() {
        return picking;
    }

    /** Neuer Stand: Was schon uebernommen ist, faellt aus der Liste. */
    void follow(GitStatus s) {
        boolean elsewhere = s == null || shown != null && !shown.root().equals(s.root());
        boolean moved = s != null && shown != null && !shown.head().equals(s.head());
        shown = s;
        if (elsewhere) stopPicking();
        else if (moved && pickFrom != null) loadCommits();
    }

    // ---------------------------------------------------------------- Mittendrin

    /** Hinweis samt Knoepfen, wenn Git mitten in etwas steckt; null = nichts laeuft. */
    Node operation(GitStatus s) {
        if (s.operation().isEmpty() || "Bisect".equals(s.operation())) return null;
        int open = s.conflicts().size();
        Label title = Ui.label(s.operation() + " in progress", "group-title");
        Label hint = Ui.label(open == 0 ? "Everything is resolved. Continue to finish it."
                : "Resolve " + Texts.count(open, "file", "files") + " under Conflicts, then continue.", "muted", "wrap");
        Button next = Ui.button("Continue", null, () -> step(s, Step.CONTINUE), "primary");
        next.setDisable(open > 0);
        HBox buttons = new HBox(6, next);
        if (!"Merge".equals(s.operation())) {
            Button skip = Ui.button("Skip", null, () -> step(s, Step.SKIP));
            skip.setTooltip(Ui.tooltip("Leave out the commit it stopped at"));
            buttons.getChildren().add(skip);
        }
        Button abort = Ui.button("Abort", null, () -> step(s, Step.ABORT));
        abort.setTooltip(Ui.tooltip("Go back to how it was before"));
        buttons.getChildren().add(abort);
        for (Node b : buttons.getChildren()) ((Button) b).setMinWidth(Button.USE_PREF_SIZE);
        VBox box = new VBox(8, title, hint, buttons);
        box.getStyleClass().add("git-operation");
        return box;
    }

    private void step(GitStatus s, Step step) {
        if (step == Step.ABORT && !app.workspace().confirm("Abort " + s.operation().toLowerCase(java.util.Locale.ROOT),
                "Go back to how it was before? What you resolved since then is lost.", "Abort")) return;
        runner.act(() -> GitService.step(s.root(), step), switch (step) {
            case CONTINUE -> s.operation() + " finished";
            case SKIP -> "Commit skipped";
            case ABORT -> s.operation() + " aborted";
        });
    }

    /** Fuer Befehle: dasselbe wie die Knoepfe, sagt aber auch, wenn es nichts zu tun gibt. */
    void command(Step step) {
        GitStatus s = app.git.status();
        if (s == null || s.operation().isEmpty()) app.workspace().toast("No merge, rebase or cherry-pick is in progress.", Tone.INFO);
        else step(s, step);
    }

    // ---------------------------------------------------------------- Rebase und Cherry-Pick

    /** Laesst einen anderen Branch waehlen, auch einen vom Server. */
    void choose(Node owner, Consumer<String> then) {
        GitStatus s = app.git.status();
        if (s == null) {
            app.workspace().toast("This is not a Git repository.", Tone.INFO);
            return;
        }
        Async.run(() -> GitService.otherBranches(s.root(), s.branch()), branches -> {
            if (branches.isEmpty()) {
                app.workspace().toast("There is no other branch.", Tone.INFO);
                return;
            }
            ContextMenu menu = new ContextMenu();
            for (String b : branches.subList(0, Math.min(MOST_BRANCHES, branches.size()))) {
                MenuItem item = new MenuItem(b);
                item.setMnemonicParsing(false);
                item.setOnAction(e -> then.accept(b));
                menu.getItems().add(item);
            }
            var at = owner.localToScreen(0, owner.getLayoutBounds().getHeight() + 4);
            menu.show(owner, at.getX(), at.getY());
        }, t -> app.workspace().toast(Texts.message(t), Tone.ERROR));
    }

    void rebase(String onto) {
        GitStatus s = app.git.status();
        if (s == null) return;
        // Was schon auf dem Server liegt, bekommt neue Hashes; danach lehnt der Server den naechsten Push ab
        String pushed = s.hasUpstream() ? " Commits that are already on the server get new hashes, so the next push has to be forced." : "";
        if (!app.workspace().confirm("Rebase", "Put the commits of " + s.branch() + " on top of " + onto + "?" + pushed, "Rebase")) return;
        runner.act(() -> GitService.rebase(s.root(), onto), s.branch() + " is now based on " + onto);
    }

    void pickFrom(String branch) {
        pickFrom = branch;
        loadCommits();
    }

    private void stopPicking() {
        pickFrom = null;
        picking.setVisible(false);
        picking.getChildren().clear();
    }

    private void loadCommits() {
        GitStatus s = app.git.status();
        String from = pickFrom;
        if (s == null || from == null) return;
        Async.run(() -> GitService.missing(s.root(), from, MOST_COMMITS), commits -> {
            if (from.equals(pickFrom)) show(s, from, commits);
        }, t -> {
            stopPicking();
            app.workspace().toast(Texts.message(t), Tone.ERROR);
        });
    }

    private void show(GitStatus s, String from, List<Commit> commits) {
        HBox head = new HBox(8, Ui.label("Only in " + from, "group-title"), Ui.label(String.valueOf(commits.size()), "badge", "tone-accent2"),
                Ui.spacer(), Ui.iconButton("fth-x", "Close this list", this::stopPicking));
        head.setAlignment(Pos.CENTER_LEFT);
        picking.getChildren().setAll(head);
        if (commits.isEmpty()) picking.getChildren().add(Ui.label("Everything from there is already here.", "muted", "wrap"));
        for (Commit c : commits) picking.getChildren().add(row(s, c));
        picking.setVisible(true);
    }

    private Node row(GitStatus s, Commit c) {
        VBox text = new VBox(Ui.label(c.subject(), "file-name"), Ui.label(c.hash() + " · " + c.author() + " · " + c.when(), "muted", "small"));
        text.setMinWidth(0);
        HBox row = new HBox(8, text, Ui.spacer(), GitPanel.rowAction("fth-corner-left-down", "Cherry-pick: copy this commit here", () -> pick(s, c)));
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("file-row");
        row.setOnMouseClicked(e -> app.workspace().openTab(new DiffTab(app, c.hash(), s.root() + "@" + c.hash(), s.root(),
                () -> GitService.show(s.root(), c.hash()))));
        return row;
    }

    private void pick(GitStatus s, Commit c) {
        runner.act(() -> GitService.cherryPick(s.root(), c.hash()), "Copied “" + Texts.shorten(c.subject(), 50) + "”");
    }
}
