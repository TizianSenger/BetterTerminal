package dev.nox.git;

import dev.nox.core.Async;
import dev.nox.ext.AppContext;
import dev.nox.ext.Workspace.Tone;
import dev.nox.git.GitService.Commit;
import dev.nox.git.GitStatus.Change;
import dev.nox.ui.Ui;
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
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/** Seitenleiste zum Stagen, Committen, Pushen und Branch-Wechsel. */
public final class GitPanel extends BorderPane {
    private static final int MAX_ROWS = 300;

    /** Eine Git-Aktion, die fehlschlagen darf. */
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
                Ui.iconButton("fth-refresh-cw", "Abrufen (Fetch)", this::fetch),
                Ui.iconButton("fth-download", "Holen (Pull)", this::pull),
                Ui.iconButton("fth-upload", "Hochladen (Push)", this::push));
        HBox header = new HBox(6, branch, actions);
        header.setAlignment(Pos.CENTER);
        header.getStyleClass().add("panel-header");

        message.setPromptText("Commit-Nachricht (Strg+Enter)");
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
        VBox commitBox = new VBox(8, message, commit);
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
        actions.setDisable(!repo);
        branch.setDisable(!repo);
        message.setDisable(!repo);
        lists.getChildren().clear();
        updateCommitButton();
        if (!repo) {
            branch.setText("Kein Repository");
            history.getChildren().clear();
            historyKey = "";
            lists.getChildren().add(Ui.label("Dieser Ordner gehört zu keinem Git-Repository.", "muted", "wrap"));
            return;
        }
        branch.setText(s.branch() + (s.detached() ? " (losgelöst)" : ""));
        addGroup("Konflikte", s.conflicts(), s, false, "danger");
        addGroup("Staged", s.staged(), s, true, "success");
        addGroup("Unstaged", s.unstaged(), s, false, "warning");
        addGroup("Neue Dateien", s.untracked(), s, false, "accent2");
        if (s.changes().isEmpty()) {
            lists.getChildren().add(Ui.label("Alles sauber, keine Änderungen.", "muted", "wrap"));
        }
        loadHistory(s);
    }

    private void updateCommitButton() {
        GitStatus s = app.git.status();
        int staged = s == null ? 0 : s.staged().size();
        commit.setText(staged == 0 ? "Commit" : "Commit (" + staged + ")");
        commit.setDisable(working || staged == 0 || message.getText().isBlank());
    }

    private void addGroup(String title, List<Change> changes, GitStatus s, boolean staged, String tone) {
        if (changes.isEmpty()) return;
        List<String> paths = changes.stream().map(Change::path).toList();
        Button all = staged
                ? Ui.iconButton("fth-minus", "Alle aus Staged entfernen", () -> act(() -> GitService.unstage(s.root(), paths), null))
                : Ui.iconButton("fth-plus", "Alle stagen", () -> act(() -> GitService.stage(s.root(), paths), null));
        HBox head = new HBox(8, Ui.label(title, "group-title"), Ui.label(String.valueOf(changes.size()), "badge", "tone-" + tone),
                Ui.spacer(), all);
        head.setAlignment(Pos.CENTER_LEFT);
        VBox group = new VBox(head);
        for (Change c : changes.subList(0, Math.min(MAX_ROWS, changes.size()))) {
            group.getChildren().add(changeRow(c, s.root(), staged, tone));
        }
        if (changes.size() > MAX_ROWS) {
            group.getChildren().add(Ui.label("… und " + (changes.size() - MAX_ROWS) + " weitere", "muted"));
        }
        lists.getChildren().add(group);
    }

    private Node changeRow(Change c, Path root, boolean staged, String tone) {
        int slash = c.path().lastIndexOf('/', c.path().length() - 2);
        Label name = Ui.label(c.path().substring(slash + 1), "file-name");
        Label dir = Ui.label(slash < 0 ? "" : c.path().substring(0, slash), "muted", "file-dir");
        name.setMinWidth(USE_PREF_SIZE);
        char code = staged ? c.index() : c.kind() == GitStatus.Kind.UNTRACKED ? 'N' : c.worktree();
        Label letter = Ui.label(String.valueOf(code), "status-letter", "tone-" + tone);
        Button move = staged
                ? Ui.iconButton("fth-minus", "Aus Staged entfernen", () -> act(() -> GitService.unstage(root, List.of(c.path())), null))
                : Ui.iconButton("fth-plus", "Stagen", () -> act(() -> GitService.stage(root, List.of(c.path())), null));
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
            addCommits("Eingehend", both.get(0), s.root(), "accent2");
            addCommits("Verlauf", both.get(1), s.root(), null);
        }, t -> history.getChildren().clear()); // Repo ohne Commits
    }

    private void addCommits(String title, List<Commit> commits, Path root, String tone) {
        if (commits.isEmpty()) return;
        history.getChildren().add(Ui.label(title, "group-title"));
        for (Commit c : commits) {
            Label dot = Ui.label("●", "commit-dot", "tone-" + (tone != null ? tone : c.pushed() ? "muted" : "info"));
            Label subject = Ui.label(c.subject(), "file-name");
            Label meta = Ui.label(c.hash() + " · " + c.author() + " · " + c.when()
                    + (tone == null && !c.pushed() ? " · nur lokal" : ""), "muted", "small");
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
            javafx.application.Platform.runLater(message::clear);
        }, "Commit erstellt");
    }

    public void fetch() {
        GitStatus s = app.git.status();
        if (s != null) act(() -> GitService.fetch(s.root(), true), "Abgerufen");
    }

    public void pull() {
        GitStatus s = app.git.status();
        if (s != null) act(() -> GitService.pull(s.root()), "Aktuell");
    }

    public void push() {
        GitStatus s = app.git.status();
        if (s != null) act(() -> GitService.push(s.root(), s.hasUpstream()), "Hochgeladen");
    }

    private void showBranches() {
        GitStatus s = app.git.status();
        if (s == null) return;
        Async.run(() -> GitService.branches(s.root()), branches -> {
            ContextMenu menu = new ContextMenu();
            MenuItem create = new MenuItem("Neuer Branch …", Ui.icon("fth-plus"));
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
            act(() -> GitService.switchTo(s.root(), name), "Gewechselt zu " + name);
        }
    }

    public void createBranch() {
        GitStatus s = app.git.status();
        if (s == null) return;
        app.workspace().prompt("Neuer Branch", "Zweigt von " + s.branch() + " ab.", "")
                .ifPresent(n -> act(() -> GitService.createBranch(s.root(), n.trim()), "Branch " + n.trim() + " erstellt"));
    }
}
