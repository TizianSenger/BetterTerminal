package dev.gimbal.git;

import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.WorkEvents;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.git.GitService.Commit;
import dev.gimbal.git.GitStatus.Change;
import dev.gimbal.ui.Ui;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/** Seitenleiste zum Stagen, Committen, Pushen und Branch-Wechsel. */
public final class GitPanel extends BorderPane {
    private static final int MAX_ROWS = 300;

    /** Eine Git-Aktion, die fehlschlagen darf. */
@FunctionalInterface
    private interface GitAction {
        void run() throws IOException;
    }

    private final AppContext app;
    private final Button branch = new Button();
    private final TextArea message = new TextArea();
    private final Button commit;
    private final VBox lists = new VBox(14);
    private final VBox history = new VBox();
    private final HBox actions;
    private final VBox commitBox;
    private final Region fill = Ui.spacer();
    private String historyKey = "";
    private boolean working;

    public GitPanel(AppContext app) {
        this.app = app;
        getStyleClass().addAll("side-panel", "git-panel");

        branch.getStyleClass().add("branch-button");
        branch.setGraphic(Ui.icon("fth-git-branch"));
        branch.setMaxWidth(Double.MAX_VALUE);
        branch.setOnAction(e -> showBranches());
        HBox.setHgrow(branch, Priority.ALWAYS);

        actions = new HBox(2,
                Ui.iconButton("fth-refresh-cw", "Fetch", this::fetch),
                Ui.iconButton("fth-download", "Pull", this::pull),
                Ui.iconButton("fth-upload", "Push", this::push));
        Button close = Ui.iconButton("fth-x", "Close this panel", () -> app.commands.run("git.panel"));
        close.getStyleClass().add("git-close");
        HBox header = new HBox(6, branch, fill, actions, close);
        header.setAlignment(Pos.CENTER);
        header.getStyleClass().add("panel-header");

        message.setPromptText("Commit message (Ctrl+Enter)");
        message.setPrefRowCount(3);
        message.setWrapText(true);
        message.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER && e.isControlDown()) {
                e.consume();
                commit();
            }
        });
        commit = Ui.button("Commit", "fth-check", this::commit, "primary");
        commit.setMaxWidth(Double.MAX_VALUE);
        commitBox = new VBox(8, message, commit);
        commitBox.getStyleClass().add("commit-box");

        VBox body = new VBox(14, commitBox, lists, history);
        body.getStyleClass().add("panel-body");
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        setTop(header);
        setCenter(scroll);

        app.git.statusProperty().addListener((o, a, b) -> {
            if (!Objects.equals(a, b)) show(b);
        });
        message.textProperty().addListener((o, a, b) -> updateCommitButton());
        show(app.git.status());
    }

    private void show(GitStatus s) {
        boolean repo = s != null;
        // Ohne Repository gibt es nichts zu tun, also auch keine ausgegrauten Felder
        fill.setManaged(!repo);
        for (Node n : new Node[]{branch, actions, commitBox}) {
            n.setVisible(repo);
            n.setManaged(repo);
        }
        lists.getChildren().clear();
        updateCommitButton();
        if (!repo) {
            history.getChildren().clear();
            historyKey = "";
            Label title = Ui.label("No repository here", "empty-title");
            Label text = Ui.label("Create one to see changes, commit and compare versions. Your files stay as they are.", "muted", "wrap");
            lists.getChildren().add(new VBox(10, title, text,
                    Ui.button("Create repository", "fth-git-branch", this::createRepository, "primary")));
            return;
        }
        branch.setText(s.branch() + (s.detached() ? " (detached)" : ""));
        addGroup("Conflicts", s.conflicts(), s, false, "danger");
        addGroup("Staged", s.staged(), s, true, "success");
        addGroup("Unstaged", s.unstaged(), s, false, "warning");
        addGroup("New files", s.untracked(), s, false, "accent2");
        if (s.changes().isEmpty()) {
            lists.getChildren().add(Ui.label("All clean, no changes.", "muted", "wrap"));
        }
        loadHistory(s);
    }

    private void createRepository() {
        Path dir = app.workspace().directoryProperty().get();
        if (dir == null || !app.workspace().confirm("Create repository", "Create a Git repository in “" + dir + "”?", "Create")) return;
        Async.run(() -> {
            GitService.init(dir);
            return null;
        }, x -> {
            app.git.refresh();
            app.workspace().toast("Repository created", Tone.SUCCESS);
        }, t -> app.workspace().toast(Texts.message(t), Tone.ERROR));
    }

    private void updateCommitButton() {
        GitStatus s = app.git.status();
        int staged = s == null ? 0 : s.staged().size();
        commit.setText(staged == 0 ? "Commit" : "Commit (" + staged + ")");
        commit.setDisable(working || staged == 0 || message.getText().isBlank());
    }

    private void addGroup(String title, List<Change> changes, GitStatus s, boolean staged, String tone) {
        if (changes.isEmpty()) return;
        List<String> paths = changes.stream().flatMap(c -> pathsOf(c, staged).stream()).toList();
        Button all = staged
                ? Ui.iconButton("fth-minus", "Unstage all", () -> act(() -> GitService.unstage(s.root(), paths), null))
                : Ui.iconButton("fth-plus", "Stage all", () -> act(() -> GitService.stage(s.root(), paths), null));
        HBox head = new HBox(8, Ui.label(title, "group-title"), Ui.label(String.valueOf(changes.size()), "badge", "tone-" + tone),
                Ui.spacer(), all);
        head.setAlignment(Pos.CENTER_LEFT);
        VBox group = new VBox(head);
        for (Change c : changes.subList(0, Math.min(MAX_ROWS, changes.size()))) {
            group.getChildren().add(changeRow(c, s.root(), staged, tone));
        }
        if (changes.size() > MAX_ROWS) {
            group.getChildren().add(Ui.label("… and " + (changes.size() - MAX_ROWS) + " more", "muted"));
        }
        lists.getChildren().add(group);
    }

    /** Eine Umbenennung besteht aus zwei Haelften; zurueckgenommen werden muessen beide. */
    private static List<String> pathsOf(Change c, boolean unstage) {
        return unstage && c.index() == 'R' && c.originalPath() != null ? List.of(c.path(), c.originalPath()) : List.of(c.path());
    }

    private Node changeRow(Change c, Path root, boolean staged, String tone) {
        int slash = c.path().lastIndexOf('/', c.path().length() - 2);
        Label name = Ui.label(c.path().substring(slash + 1), "file-name");
        Label dir = Ui.label(slash < 0 ? "" : c.path().substring(0, slash), "muted", "file-dir");
        name.setMinWidth(USE_PREF_SIZE);
        char code = staged ? c.index() : c.kind() == GitStatus.Kind.UNTRACKED ? 'N' : c.worktree();
        Label letter = Ui.label(String.valueOf(code), "status-letter", "tone-" + tone);
        Button move = staged
                ? Ui.iconButton("fth-minus", "Unstage", () -> act(() -> GitService.unstage(root, pathsOf(c, true)), null))
                : Ui.iconButton("fth-plus", "Stage", () -> act(() -> GitService.stage(root, List.of(c.path())), null));
        move.getStyleClass().add("row-action");
        HBox row = new HBox(8, letter, name, dir, Ui.spacer(), move);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("file-row");
        row.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) app.workspace().openFile(root.resolve(c.path()));
            else app.workspace().openTab(new DiffTab(app, name.getText() + (staged ? " (staged)" : " (diff)"),
                    root + ":" + c.path() + ":" + staged, root, () -> GitService.diff(root, c, staged)));
        });
        return row;
    }

    private void loadHistory(GitStatus s) {
        Async.run(() -> {
            List<Commit> incoming = s.incomingCommits() > 0 ? GitService.incoming(s.root(), 20) : List.of();
            return List.of(incoming, GitService.log(s.root(), 25));
        }, both -> {
            if (app.git.status() == null || !app.git.status().root().equals(s.root())) return;
            String key = s.root() + both.toString();
            if (key.equals(historyKey)) return;
            historyKey = key;
            history.getChildren().clear();
            addCommits("Incoming", both.get(0), s.root(), "accent2");
            addCommits("History", both.get(1), s.root(), null);
        }, t -> history.getChildren().clear()); // Repo ohne Commits
    }

    private void addCommits(String title, List<Commit> commits, Path root, String tone) {
        if (commits.isEmpty()) return;
        history.getChildren().add(Ui.label(title, "group-title"));
        for (Commit c : commits) {
            Label dot = Ui.label("●", "commit-dot", "tone-" + (tone != null ? tone : c.pushed() ? "muted" : "info"));
            Label subject = Ui.label(c.subject(), "file-name");
            Label meta = Ui.label(c.hash() + " · " + c.author() + " · " + c.when()
                    + (tone == null && !c.pushed() ? " · local only" : ""), "muted", "small");
            VBox text = new VBox(subject, meta);
            text.setMinWidth(0);
            HBox row = new HBox(10, dot, text);
            row.getStyleClass().add("file-row");
            row.setOnMouseClicked(e -> app.workspace().openTab(new DiffTab(app, c.hash(),
                    root + "@" + c.hash(), root, () -> GitService.show(root, c.hash()))));
            history.getChildren().add(row);
        }
    }

    /** Git-Aktion im Hintergrund; Fehler landen als Hinweis beim Nutzer. */
    private void act(GitAction action, String success) {
        if (working) return;
        working = true;
        updateCommitButton();
        actions.setDisable(true);
        Async.run(() -> {
            action.run();
            return null;
        }, x -> {
            finish();
            if (success != null) app.workspace().toast(success, Tone.SUCCESS);
        }, t -> {
            finish();
            app.workspace().toast(t.getMessage(), Tone.ERROR);
        });
    }

    private void finish() {
        working = false;
        actions.setDisable(false);
        updateCommitButton();
        app.git.refresh();
    }

    private void commit() {
        GitStatus s = app.git.status();
        String text = message.getText().strip();
        if (s == null || text.isEmpty() || s.staged().isEmpty()) return;
        act(() -> {
            GitService.commit(s.root(), text);
            javafx.application.Platform.runLater(() -> {
                message.clear();
                app.work.tell(WorkEvents.Listener::committed);
            });
        }, "Commit created");
    }

    public void fetch() {
        GitStatus s = app.git.status();
        if (s != null) act(() -> GitService.fetch(s.root()), "Fetched");
    }

    public void pull() {
        GitStatus s = app.git.status();
        if (s != null) act(() -> GitService.pull(s.root()), "Up to date");
    }

    public void push() {
        GitStatus s = app.git.status();
        if (s != null) act(() -> {
            GitService.push(s.root(), s.hasUpstream());
            javafx.application.Platform.runLater(() -> app.work.tell(WorkEvents.Listener::pushed));
        }, "Pushed");
    }

    private void showBranches() {
        GitStatus s = app.git.status();
        if (s == null) return;
        Async.run(() -> GitService.branches(s.root()), branches -> {
            ContextMenu menu = new ContextMenu();
            MenuItem create = new MenuItem("New branch …", Ui.icon("fth-plus"));
            create.setOnAction(e -> createBranch());
            menu.getItems().addAll(create, new SeparatorMenuItem());
            for (String b : branches.subList(0, Math.min(25, branches.size()))) {
                MenuItem item = new MenuItem(b, b.equals(s.branch()) ? Ui.icon("fth-check") : null);
                item.setMnemonicParsing(false);
                item.setOnAction(e -> switchTo(b));
                menu.getItems().add(item);
            }
            menu.show(branch, Side.BOTTOM, 0, 4);
        }, t -> app.workspace().toast(t.getMessage(), Tone.ERROR));
    }

    public void switchTo(String name) {
        GitStatus s = app.git.status();
        if (s != null && !name.equals(s.branch())) {
            act(() -> GitService.switchTo(s.root(), name), "Switched to " + name);
        }
    }

    public void createBranch() {
        GitStatus s = app.git.status();
        if (s == null) return;
        app.workspace().prompt("New branch", "Based on " + s.branch() + ".", "")
                .ifPresent(n -> act(() -> GitService.createBranch(s.root(), n.trim()), "Branch " + n.trim() + " created"));
    }
}
