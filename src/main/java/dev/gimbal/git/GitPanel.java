package dev.gimbal.git;

import dev.gimbal.core.ProjectGroup;
import dev.gimbal.core.ProjectGroups;
import java.util.Optional;
import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.core.Trash;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.WorkEvents;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.git.GitService.Commit;
import dev.gimbal.git.GitService.LastCommit;
import dev.gimbal.git.GitService.Stash;
import dev.gimbal.git.GitStatus.Change;
import dev.gimbal.ui.Ui;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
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
    interface GitAction {
        void run() throws IOException;
    }

    private final AppContext app;
    private final Button branch = new Button();
    private final TextArea message = new TextArea();
    private final Button commit;
    private final VBox lists = new VBox(14);
    private final VBox history = new VBox();
    private final VBox stashes = new VBox();
    private final CheckBox amend = new CheckBox("Amend last commit");
    private final Button stash = Ui.button("Stash", "fth-archive", this::stash);
    /** Der Commit, den ein Haken bei "Amend" ersetzt; null = keiner. */
    private LastCommit amended;
    private Path shownRoot;
    /** In einer Projektgruppe: ihre Repositories zum Umschalten. */
    private final HBox repos = new HBox(4);
    private final HBox actions;
    private final VBox commitBox;
    private final Region fill = Ui.spacer();
    private String historyKey = "";
    private boolean working;
    private final BranchWork work;

    public GitPanel(AppContext app) {
        this.app = app;
        work = new BranchWork(app, this::act);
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
        amend.setTooltip(Ui.tooltip("Replace the last commit: change its message or add the staged files"));
        amend.setMinWidth(0);
        amend.setOnAction(e -> {
            if (amend.isSelected()) startAmend();
            else stopAmend();
        });
        stash.setTooltip(Ui.tooltip("Put all changes aside, including new files"));
        stash.setMinWidth(USE_PREF_SIZE);
        HBox extras = new HBox(8, amend, Ui.spacer(), stash);
        extras.setAlignment(Pos.CENTER_LEFT);
        commitBox = new VBox(8, message, commit, extras);
        commitBox.getStyleClass().add("commit-box");

        stashes.managedProperty().bind(Bindings.isNotEmpty(stashes.getChildren()));
        VBox body = new VBox(14, commitBox, lists, work.picking(), stashes, history);
        body.getStyleClass().add("panel-body");
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        repos.getStyleClass().add("git-repos");
        repos.setAlignment(Pos.CENTER_LEFT);
        setTop(new VBox(header, repos));
        setCenter(scroll);
        showRepos(app.git.status());
        app.groups.onChange(() -> showRepos(app.git.status()));

        app.git.statusProperty().addListener((o, a, b) -> showRepos(b));
        app.git.statusProperty().addListener((o, a, b) -> {
            if (!Objects.equals(a, b)) show(b);
        });
        app.git.untrustedProperty().addListener((o, a, b) -> show(app.git.status()));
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
        Path root = repo ? s.root() : null;
        if (!Objects.equals(root, shownRoot)) {
            shownRoot = root;
            stopAmend(); // der Haken gilt dem Commit des vorigen Projekts
        }
        updateCommitButton();
        work.follow(s);
        if (!repo) {
            history.getChildren().clear();
            stashes.getChildren().clear();
            historyKey = "";
            Path untrusted = app.git.untrustedProperty().get();
            if (untrusted != null) {
                lists.getChildren().add(trustNotice(untrusted));
                return;
            }
            if (!GitService.installed()) {
                lists.getChildren().add(gitMissing());
                return;
            }
            Label title = Ui.label("No repository here", "empty-title");
            Label text = Ui.label("Create one to see changes, commit and compare versions. Your files stay as they are.", "muted", "wrap");
            lists.getChildren().add(new VBox(10, title, text,
                    Ui.button("Create repository", "fth-git-branch", this::createRepository, "primary")));
            return;
        }
        branch.setText(s.branch() + (s.detached() ? " (detached)" : ""));
        Node operation = work.operation(s);
        if (operation != null) lists.getChildren().add(operation);
        addGroup("Conflicts", s.conflicts(), s, false, "danger");
        addGroup("Staged", s.staged(), s, true, "success");
        addGroup("Unstaged", s.unstaged(), s, false, "warning");
        addGroup("New files", s.untracked(), s, false, "accent2");
        if (s.changes().isEmpty()) {
            lists.getChildren().add(Ui.label("All clean, no changes.", "muted", "wrap"));
        }
        loadStashes(s);
        loadHistory(s);
    }

    /** Hooks oder Einstellungen des Repositorys koennten Programme starten; ein geklontes hat so etwas nie. */
    private Node trustNotice(Path root) {
        Label title = Ui.label("Trust this repository?", "empty-title");
        Label text = Ui.label("Its own Git settings or hooks can start programs, which happens when a repository comes from an archive "
                + "instead of being cloned. Gimbal doesn't run Git here until you trust it. Trust it only if you know where it comes from.", "muted", "wrap");
        Label where = Ui.label(root.toString(), "muted", "small", "wrap");
        return new VBox(10, title, text, where, Ui.button("Trust repository", "fth-shield", () -> {
            app.lsp.trust(root);
            app.git.refresh();
        }, "primary"));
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

    /** Ohne Git auf dem Rechner: sagen, was fehlt, statt so zu tun, als gaebe es hier kein Repository. */
    private Node gitMissing() {
        Label title = Ui.label("Git is not installed", "empty-title");
        Label text = Ui.label("Gimbal uses the Git on your computer for changes, commits and branches. After installing it, restart Gimbal.", "muted", "wrap");
        VBox box = new VBox(10, title, text);
        String install = GitService.installCommand();
        if (install.isEmpty()) {
            box.getChildren().add(Ui.label("Install the package \u201cgit\u201d with your package manager, for example: sudo apt install git", "muted", "wrap"));
        } else {
            box.getChildren().add(Ui.button("Install in terminal", "fth-download", () -> {
                if (app.workspace().confirm("Install Git", "This runs: " + install, "Install")) {
                    app.workspace().runInTerminal(Path.of(System.getProperty("user.home")), shell -> install);
                }
            }, "primary"));
        }
        return box;
    }

    /** Liegt das Repository in einer Projektgruppe, stehen oben alle ihre Ordner; ein Klick zeigt deren Stand. */
    private void showRepos(GitStatus s) {
        Optional<ProjectGroup> group = s == null ? Optional.empty() : ProjectGroups.containing(s.root());
        repos.getChildren().clear();
        boolean show = group.isPresent() && group.get().folders().size() > 1;
        repos.setVisible(show);
        repos.setManaged(show);
        if (!show) return;
        for (Path folder : group.get().folders()) {
            Button b = new Button(dev.gimbal.core.Texts.name(folder));
            b.setMnemonicParsing(false);
            b.getStyleClass().addAll("flat", "git-repo");
            if (dev.gimbal.core.PathUtil.startsWith(s.root(), folder) || dev.gimbal.core.PathUtil.startsWith(folder, s.root())) b.getStyleClass().add("current");
            b.setTooltip(Ui.tooltip("Show Git for " + folder));
            b.setOnAction(e -> app.git.setDirectory(folder));
            repos.getChildren().add(b);
        }
        Button pullAll = Ui.iconButton("fth-download", "Pull all repositories of " + group.get().name(), () -> app.commands.run("group.pullAll"));
        pullAll.getStyleClass().add("git-pull-all");
        repos.getChildren().addAll(Ui.spacer(), pullAll);
    }

    private void updateCommitButton() {
        GitStatus s = app.git.status();
        int staged = s == null ? 0 : s.staged().size();
        String verb = amended == null ? "Commit" : "Amend";
        commit.setText(staged == 0 ? verb : verb + " (" + staged + ")");
        commit.setDisable(working || staged == 0 && amended == null || message.getText().isBlank());
        amend.setDisable(working);
        stash.setDisable(working || s == null || s.changes().isEmpty());
    }

    private void startAmend() {
        GitStatus s = app.git.status();
        if (s == null) return;
        Async.run(() -> GitService.lastCommit(s.root()), last -> {
            if (!amend.isSelected() || !s.root().equals(shownRoot)) return;
            if (last.pushed() && !app.workspace().confirm("Amend last commit", "This commit is already on the server. "
                    + "If you replace it, the next push will be rejected unless you force it. Amend anyway?", "Amend")) {
                amend.setSelected(false);
                return;
            }
            amended = last;
            if (message.getText().isBlank()) message.setText(last.message());
            updateCommitButton();
        }, t -> {
            amend.setSelected(false);
            app.workspace().toast("There is no commit to amend yet.", Tone.INFO);
        });
    }

    private void stopAmend() {
        amend.setSelected(false);
        if (amended != null && message.getText().strip().equals(amended.message())) message.clear();
        amended = null;
        updateCommitButton();
    }

    private void addGroup(String title, List<Change> changes, GitStatus s, boolean staged, String tone) {
        if (changes.isEmpty()) return;
        List<String> paths = changes.stream().flatMap(c -> pathsOf(c, staged).stream()).toList();
        Button all = staged
                ? Ui.iconButton("fth-minus", "Unstage all", () -> act(() -> GitService.unstage(s.root(), paths), null))
                : Ui.iconButton("fth-plus", "Stage all", () -> act(() -> GitService.stage(s.root(), paths), null));
        HBox head = new HBox(8, Ui.label(title, "group-title"), Ui.label(String.valueOf(changes.size()), "badge", "tone-" + tone),
                Ui.spacer());
        if (discardable(changes.get(0), staged)) {
            head.getChildren().add(Ui.iconButton("fth-rotate-ccw", "Discard all", () -> discard(s.root(), changes)));
        }
        head.getChildren().add(all);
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

    private static boolean discardable(Change c, boolean staged) {
        return !staged && c.kind() != GitStatus.Kind.CONFLICT;
    }

    private void discard(Path root, List<Change> changes) {
        boolean isNew = changes.get(0).kind() == GitStatus.Kind.UNTRACKED;
        String what = changes.size() == 1 ? "“" + changes.get(0).path() + "”" : changes.size() + " files";
        String question = isNew ? "Delete " + what + "?" : "Discard the unstaged changes in " + what + "?";
        String after = !Trash.available() ? " This can't be undone."
                : isNew ? " You can get them back from the recycle bin." : " The current version goes to the recycle bin.";
        if (!app.workspace().confirm("Discard changes", question + after, isNew ? "Delete" : "Discard")) return;
        act(() -> GitService.discard(root, changes), null);
    }

    private Node changeRow(Change c, Path root, boolean staged, String tone) {
        int slash = c.path().lastIndexOf('/', c.path().length() - 2);
        Label name = Ui.label(c.path().substring(slash + 1), "file-name");
        Label dir = Ui.label(slash < 0 ? "" : c.path().substring(0, slash), "muted", "file-dir");
        name.setMinWidth(USE_PREF_SIZE);
        char code = staged ? c.index() : c.kind() == GitStatus.Kind.UNTRACKED ? 'N' : c.worktree();
        Label letter = Ui.label(String.valueOf(code), "status-letter", "tone-" + tone);
        Button move = staged
                ? rowAction("fth-minus", "Unstage", () -> act(() -> GitService.unstage(root, pathsOf(c, true)), null))
                : rowAction("fth-plus", "Stage", () -> act(() -> GitService.stage(root, List.of(c.path())), null));
        HBox row = new HBox(8, letter, name, dir, Ui.spacer());
        if (discardable(c, staged)) {
            row.getChildren().add(rowAction("fth-rotate-ccw", "Discard changes", () -> discard(root, List.of(c))));
        }
        row.getChildren().add(move);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("file-row");
        row.setOnMouseClicked(e -> {
            // Ein Konflikt oeffnet die Ansicht zum Aufloesen statt des Unterschieds
            if (c.kind() == GitStatus.Kind.CONFLICT && !staged) {
                app.workspace().openTab(new ConflictTab(app, root, root.resolve(c.path())));
                return;
            }
            if (e.getClickCount() == 2) app.workspace().openFile(root.resolve(c.path()));
            else app.workspace().openTab(new DiffTab(app, name.getText() + (staged ? " (staged)" : " (diff)"),
                    root + ":" + c.path() + ":" + staged, root, () -> GitService.diff(root, c, staged)));
        });
        return row;
    }

    static Button rowAction(String icon, String tip, Runnable action) {
        Button b = Ui.iconButton(icon, tip, action);
        b.getStyleClass().add("row-action");
        b.setOnMouseClicked(MouseEvent::consume); // sonst oeffnet der Klick auch die Zeile
        return b;
    }

    private void loadStashes(GitStatus s) {
        if (s.stashes() == 0) {
            stashes.getChildren().clear();
            return;
        }
        Async.run(() -> GitService.stashes(s.root()), list -> {
            if (!s.root().equals(shownRoot)) return;
            stashes.getChildren().clear();
            if (!list.isEmpty()) stashes.getChildren().add(Ui.label("Stashed", "group-title"));
            for (Stash x : list) stashes.getChildren().add(stashRow(s.root(), x));
        });
    }

    private Node stashRow(Path root, Stash x) {
        Label title = Ui.label(x.title(), "file-name");
        VBox text = new VBox(title, Ui.label(x.when(), "muted", "small"));
        text.setMinWidth(0);
        HBox row = new HBox(8, text, Ui.spacer(),
                rowAction("fth-trash-2", "Delete stash", () -> {
                    if (app.workspace().confirm("Delete stash", "Delete “" + x.title() + "” with its changes? This can't be undone.", "Delete")) {
                        act(() -> GitService.dropStash(root, x), null);
                    }
                }),
                rowAction("fth-corner-left-up", "Bring back", () -> act(() -> GitService.unstash(root, x), "Changes are back")));
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("file-row");
        row.setOnMouseClicked(e -> app.workspace().openTab(new DiffTab(app, "Stash", root + "@" + x.hash(), root,
                () -> GitService.showStash(root, x))));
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
            app.actions.log("Git: " + (success == null ? "done" : success));
            if (success != null) app.workspace().toast(success, Tone.SUCCESS);
        }, t -> {
            finish();
            app.actions.log("Git: failed, " + Texts.message(t));
            app.workspace().toast(t.getMessage(), t instanceof GitService.Stopped ? Tone.WARNING : Tone.ERROR);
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
        LastCommit replaced = amended;
        if (s == null || text.isEmpty() || s.staged().isEmpty() && replaced == null) return;
        act(() -> {
            if (replaced == null) GitService.commit(s.root(), text);
            else GitService.amend(s.root(), text, replaced);
            javafx.application.Platform.runLater(() -> {
                message.clear();
                stopAmend();
                app.work.tell(WorkEvents.Listener::committed);
            });
        }, replaced == null ? "Commit created" : "Commit replaced");
    }

    public void stash() {
        GitStatus s = app.git.status();
        if (s == null || s.changes().isEmpty()) return;
        act(() -> GitService.stash(s.root()), "Changes put aside. They are in the Git panel under “Stashed”.");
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
            MenuItem rebase = new MenuItem("Rebase onto …", Ui.icon("fth-git-merge"));
            rebase.setOnAction(e -> rebase());
            MenuItem pick = new MenuItem("Cherry-pick from …", Ui.icon("fth-corner-left-down"));
            pick.setOnAction(e -> cherryPick());
            rebase.setDisable(!s.operation().isEmpty());
            pick.setDisable(!s.operation().isEmpty());
            menu.getItems().addAll(create, rebase, pick, new SeparatorMenuItem());
            for (String b : branches.subList(0, Math.min(25, branches.size()))) {
                MenuItem item = new MenuItem(b, b.equals(s.branch()) ? Ui.icon("fth-check") : null);
                item.setMnemonicParsing(false);
                item.setOnAction(e -> switchTo(b));
                menu.getItems().add(item);
            }
            menu.show(branch, Side.BOTTOM, 0, 4);
        }, t -> app.workspace().toast(t.getMessage(), Tone.ERROR));
    }

    /** Fragt, auf welchen Branch die eigenen Commits gesetzt werden. */
    public void rebase() {
        work.choose(branch, work::rebase);
    }

    /** Fragt nach einem Branch und zeigt, was es nur dort gibt. */
    public void cherryPick() {
        work.choose(branch, work::pickFrom);
    }

    public void step(GitService.Step step) {
        work.command(step);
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
