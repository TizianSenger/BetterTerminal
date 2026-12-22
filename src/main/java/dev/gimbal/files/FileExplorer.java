package dev.gimbal.files;

import dev.gimbal.core.PathUtil;
import dev.gimbal.core.ProjectGroup;
import java.util.Locale;
import dev.gimbal.core.Texts;
import dev.gimbal.core.Trash;
import dev.gimbal.core.Async;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.FileAction;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.git.GitStatus;
import dev.gimbal.terminal.ShellRegistry;
import dev.gimbal.ui.ClipboardImage;
import dev.gimbal.ui.FileTab;
import dev.gimbal.ui.Ui;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.DosFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Dateibaum des aktuellen Ordners. Folgt dem Terminal; ein Doppelklick auf einen Ordner nimmt umgekehrt
 * das Terminal mit.
 */
public final class FileExplorer extends BorderPane {
    private final AppContext app;
    private final TreeView<Path> tree = new TreeView<>();
    private final HBox crumbs = new HBox();
    private final EndPane crumbScroll = new EndPane(crumbs);
    private final TextField filter = new TextField();
    private final Map<Path, Character> gitMarks = new HashMap<>();
    private Path root;
    /** Offene Projektgruppe: Ihre Ordner stehen als oberste Eintraege im Baum; null = ein einzelner Ordner. */
    private ProjectGroup group;
    private String lastOptions = "";
    /** Die Datei des aktiven Tabs; null = keine. */
    private Path current;

    private ContextMenu moreMenu() {
        boolean hidden = app.prefs().files.showHidden;
        return new ContextMenu(
                Ui.menuItem("New folder …", "fth-folder-plus", () -> create(selectedFolder(), true)),
                Ui.menuItem("Go to home folder", "fth-home", () -> app.workspace().navigateTo(Path.of(System.getProperty("user.home")))),
                Ui.menuItem(hidden ? "Hide hidden files" : "Show hidden files", hidden ? "fth-eye-off" : "fth-eye",
                        () -> app.settings.update(s -> s.files.showHidden = !s.files.showHidden)),
                Ui.menuItem("Refresh", "fth-refresh-cw", this::refresh));
    }

    public FileExplorer(AppContext app) {
        this.app = app;
        getStyleClass().addAll("side-panel", "explorer");

        crumbScroll.getStyleClass().add("crumb-scroll");
        crumbs.setAlignment(Pos.CENTER_LEFT);

        filter.setPromptText("Filter …");
        filter.textProperty().addListener((o, a, b) -> refresh());
        filter.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) filter.clear();
        });
        Button more = Ui.iconButton("fth-more-horizontal", "More", () -> { });
        more.setOnAction(e -> moreMenu().show(more, Side.BOTTOM, 0, 4));
        HBox tools = new HBox(2,
                Ui.iconButton("fth-arrow-up", "Parent folder", this::up),
                crumbScroll,
                Ui.iconButton("fth-plus", "New file", () -> create(selectedFolder(), false)),
                more);
        HBox.setHgrow(crumbScroll, Priority.ALWAYS);
        tools.setAlignment(Pos.CENTER_LEFT);
        VBox header = new VBox(6, tools, filter);
        header.getStyleClass().add("panel-header");
        setTop(header);

        tree.setShowRoot(false);
        tree.setCellFactory(t -> new Cell());
        tree.setOnKeyPressed(e -> {
            TreeItem<Path> item = tree.getSelectionModel().getSelectedItem();
            if (e.getCode() == KeyCode.ENTER && item != null) activate(item.getValue());
            else if (e.getCode() == KeyCode.BACK_SPACE) up();
            else if (e.getCode() == KeyCode.F2 && item != null) rename(item.getValue());
            else if (e.getCode() == KeyCode.V && e.isShortcutDown() && ClipboardImage.available()) ClipboardImage.paste(app, selectedFolder());
            else if (e.getCode() == KeyCode.DELETE && item != null) delete(item.getValue());
            else return;
            e.consume();
        });
        setCenter(tree);

        app.git.statusProperty().addListener((o, a, b) -> {
            updateGitMarks(b);
            refresh();
        });
        app.settings.onChange(s -> {
            String options = s.files.showHidden + "|" + s.git.decorateExplorer;
            if (options.equals(lastOptions)) return;
            lastOptions = options;
            updateGitMarks(app.git.status());
            refresh();
        });
    }

    /** Zeigt die Ordner einer Projektgruppe nebeneinander als oberste Eintraege, etwa frontend und backend. */
    public void showGroup(ProjectGroup g) {
        if (g.equals(group) && tree.getRoot() != null) {
            refresh();
            return;
        }
        group = g;
        root = null;
        if (!filter.getText().isEmpty()) filter.clear();
        crumbs.getChildren().clear();
        Button name = new Button(g.name());
        name.setMnemonicParsing(false);
        name.setGraphic(Ui.icon("fth-layers"));
        name.getStyleClass().addAll("crumb", "current");
        name.setTooltip(Ui.tooltip("Project group " + g.file()));
        crumbs.getChildren().add(name);
        TreeItem<Path> top = new TreeItem<>(g.file());
        top.setExpanded(true);
        for (Path folder : g.folders()) {
            FolderItem item = new FolderItem(folder);
            top.getChildren().add(item);
            item.setExpanded(g.folders().size() <= 3);
        }
        tree.setRoot(top);
        if (getScene() != null) Ui.reveal(tree, 6, 0);
    }

    /**
     * Hebt die Datei des aktiven Tabs im Baum hervor. Liegt sie ausserhalb des gezeigten Projekts, oder zeigt er gar
     * keins, sondern etwa den Benutzerordner, springt er in ihren Ordner; in einem Projekt bleibt er stehen, damit man
     * beim Lesen die Uebersicht behaelt.
     *
     * @param file null = kein Tab mit Datei
     */
    public void follow(Path file) {
        current = file;
        boolean outside = file != null && file.getParent() != null
                && (group != null ? group.folders().stream().noneMatch(file::startsWith)
                : root == null || !file.startsWith(root)
                // Im Benutzerordner oder auf dem Laufwerk saehe man die Datei tief unten ohnehin nicht
                || PathUtil.neverAProject(root) && !root.equals(file.getParent()));
        if (outside) show(file.getParent());
        else if (getScene() != null) tree.refresh(); // ausgeblendet gibt es nichts neu zu zeichnen
        if (file != null) reveal(file);
    }

    /** Klappt die Ordner bis zur Datei auf und holt sie ins Bild, wie "Auto Reveal" in VS Code. */
    private void reveal(Path file) {
        TreeItem<Path> top = tree.getRoot();
        if (top == null || file.getParent() == null) return;
        TreeItem<Path> start = group == null ? top
                : top.getChildren().stream().filter(c -> file.startsWith(c.getValue())).findFirst().orElse(null);
        if (start != null && file.startsWith(start.getValue())) descend(start, file, true);
    }

    /** @param fresh darf den Ordner noch einmal lesen, falls die Datei darin noch fehlt */
    private void descend(TreeItem<Path> item, Path file, boolean fresh) {
        if (!file.equals(current)) return; // inzwischen ist eine andere Datei dran
        Path dir = item.getValue();
        Path next = dir.resolve(file.getName(dir.getNameCount()));
        TreeItem<Path> child = item.getChildren().stream().filter(c -> c.getValue().equals(next)).findFirst().orElse(null);
        if (child == null) {
            if (fresh) load(item, () -> descend(item, file, false)); // noch nicht gelesen
            return; // etwa versteckt oder weggefiltert
        }
        if (next.equals(file)) {
            tree.getSelectionModel().select(child);
            int row = tree.getRow(child);
            if (row >= 0) tree.scrollTo(Math.max(0, row - 3));
            return;
        }
        if (!child.isExpanded()) child.setExpanded(true);
        load(child, () -> descend(child, file, false));
    }

    /** Fuer Tests: die hervorgehobene Datei, sonst null. */
    public Path current() {
        return current;
    }

    /** Fuer Tests: die gezeigte Gruppe, sonst null. */
    public ProjectGroup group() {
        return group;
    }

    public void show(Path dir) {
        if (dir == null || group == null && dir.equals(root)) {
            refresh();
            return;
        }
        group = null;
        root = dir;
        if (!filter.getText().isEmpty()) filter.clear();
        buildCrumbs();
        TreeItem<Path> item = new TreeItem<>(dir);
        item.setExpanded(true);
        tree.setRoot(item);
        load(item);
        if (getScene() != null) Ui.reveal(tree, 6, 0);
    }

    private void buildCrumbs() {
        crumbs.getChildren().clear();
        crumbScroll.showEnd(); // der aktuelle Ordner steht am Ende
        List<Path> parts = new ArrayList<>();
        for (Path p = root; p != null; p = p.getParent()) parts.add(0, p);
        for (int i = 0; i < parts.size(); i++) {
            Path p = parts.get(i);
            Button b = new Button(Texts.name(p));
            b.setMnemonicParsing(false);
            b.getStyleClass().add("crumb");
            if (i == parts.size() - 1) b.getStyleClass().add("current");
            b.setOnAction(e -> app.workspace().navigateTo(p));
            if (i > 0) crumbs.getChildren().add(Ui.icon("fth-chevron-right", "crumb-separator"));
            crumbs.getChildren().add(b);
        }
    }

    // ---------------------------------------------------------------- Inhalt

    /** Liest alle aufgeklappten Ordner neu und uebernimmt nur Unterschiede, damit nichts zuklappt. */
    public void refresh() {
        if (tree.getRoot() != null) reload(tree.getRoot());
        tree.refresh();
    }

    private void reload(TreeItem<Path> item) {
        load(item);
        for (TreeItem<Path> child : item.getChildren()) if (child.isExpanded()) reload(child);
    }

    private record Entry(Path path, boolean directory) {}

    private void load(TreeItem<Path> item) {
        load(item, null);
    }

    /** @param then laeuft, sobald der Inhalt da ist; null = nichts */
    private void load(TreeItem<Path> item, Runnable then) {
        Path dir = item.getValue();
        boolean hidden = app.prefs().files.showHidden;
        // In einer Gruppe stehen ihre Ordner fest oben; der Filter gilt fuer deren Inhalt
        if (group != null && item == tree.getRoot()) return;
        boolean top = group == null ? item == tree.getRoot() : item.getParent() == tree.getRoot();
        String needle = top ? filter.getText().trim().toLowerCase(Locale.ROOT) : "";
        Async.run(() -> list(dir, hidden, needle), entries -> {
            // Ergebnis verwerfen, wenn inzwischen weitergetippt wurde
            boolean stale = top && !needle.equals(filter.getText().trim().toLowerCase(Locale.ROOT));
            if (!stale) merge(item, entries);
            if (then != null) then.run();
        }, t -> merge(item, List.of()));
    }

    private static List<Entry> list(Path dir, boolean hidden, String needle) throws IOException {
        List<Entry> result = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path p : stream) {
                String name = Texts.name(p);
                if (!needle.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(needle)) continue;
                if (!hidden && (name.startsWith(".") || isHidden(p))) continue;
                result.add(new Entry(p, Files.isDirectory(p)));
            }
        }
        result.sort(Comparator.comparing((Entry e) -> !e.directory)
                .thenComparing(e -> Texts.name(e.path), String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private static boolean isHidden(Path p) {
        try {
            if (ShellRegistry.isWindows()) {
                // Files.isHidden uebersieht versteckte Ordner wie die alten Verknuepfungen im Benutzerprofil.
                DosFileAttributes a = Files.readAttributes(p, DosFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                return a.isHidden() || a.isSystem();
            }
            return Files.isHidden(p);
        } catch (IOException e) {
            return true;
        }
    }

    private void merge(TreeItem<Path> item, List<Entry> entries) {
        List<Path> now = entries.stream().map(Entry::path).toList();
        List<Path> before = item.getChildren().stream().map(TreeItem::getValue).toList();
        if (now.equals(before)) return;
        Map<Path, TreeItem<Path>> old = new HashMap<>();
        item.getChildren().forEach(c -> old.put(c.getValue(), c));
        TreeItem<Path> selection = tree.getSelectionModel().getSelectedItem();
        Path selected = selection == null ? null : selection.getValue();
        List<TreeItem<Path>> children = new ArrayList<>();
        for (Entry e : entries) {
            TreeItem<Path> kept = old.get(e.path);
            boolean sameKind = kept != null && kept instanceof FolderItem == e.directory;
            children.add(sameKind ? kept : e.directory ? new FolderItem(e.path) : new TreeItem<>(e.path));
        }
        item.getChildren().setAll(children);
        children.stream().filter(c -> Objects.equals(c.getValue(), selected)).findFirst()
                .ifPresent(c -> tree.getSelectionModel().select(c));
    }

    /** Laedt seinen Inhalt erst beim Aufklappen. */
    private final class FolderItem extends TreeItem<Path> {
        FolderItem(Path p) {
            super(p);
            expandedProperty().addListener((o, a, open) -> {
                if (open) load(this);
            });
        }

        @Override
        public boolean isLeaf() {
            return false;
        }
    }

    private void updateGitMarks(GitStatus s) {
        gitMarks.clear();
        if (s == null || !app.prefs().git.decorateExplorer) return;
        for (GitStatus.Change c : s.changes()) {
            char mark = switch (c.kind()) {
                case UNTRACKED -> 'N';
                case CONFLICT -> '!';
                case TRACKED -> c.worktree() != '.' ? c.worktree() : c.index();
            };
            Path p = s.root().resolve(c.path()).normalize();
            gitMarks.put(p, mark);
            // Uebergeordnete Ordner bekommen einen Punkt
            for (Path up = p.getParent(); up != null && !up.equals(s.root()); up = up.getParent()) {
                gitMarks.putIfAbsent(up, '•');
            }
        }
    }

    // ---------------------------------------------------------------- Aktionen

    private void activate(Path p) {
        TreeItem<Path> item = tree.getSelectionModel().getSelectedItem();
        // In einer Gruppe bleibt der Baum stehen: Der Ordner klappt auf, das Terminal geht trotzdem mit
        if (group != null && item != null && p.equals(item.getValue()) && !item.isLeaf()) item.setExpanded(!item.isExpanded());
        if (Files.isDirectory(p)) app.workspace().navigateTo(p);
        else app.workspace().openFile(p);
    }

    private void up() {
        if (group != null) {
            Path parent = group.commonParent();
            if (parent != null) app.workspace().navigateTo(parent);
            return;
        }
        if (root != null && root.getParent() != null) app.workspace().navigateTo(root.getParent());
    }

    private Path selectedFolder() {
        TreeItem<Path> item = tree.getSelectionModel().getSelectedItem();
        if (item == null) return group != null ? group.folders().get(0) : root;
        return Files.isDirectory(item.getValue()) ? item.getValue() : item.getValue().getParent();
    }

    private void create(Path folder, boolean directory) {
        if (folder == null) return;
        app.workspace().prompt(directory ? "New folder" : "New file", "In " + folder, "").ifPresent(name -> {
            try {
                Path target = child(folder, name);
                if (directory) {
                    Files.createDirectory(target);
                } else {
                    Files.createFile(target);
                    app.workspace().openFile(target);
                }
                refresh();
            } catch (IOException | RuntimeException e) {
                app.workspace().toast("Creating failed: " + describe(e), Tone.ERROR);
            }
        });
    }

    private void rename(Path p) {
        app.workspace().prompt("Rename", p.toString(), Texts.name(p)).ifPresent(name -> {
            try {
                Path folder = p.getParent();
                if (folder == null) throw new IOException("A drive can't be renamed");
                Path target = child(folder, name);
                // Nur Gross-/Kleinschreibung zu aendern ist erlaubt, eine andere Datei zu ersetzen nicht.
                if (Files.exists(target) && !Files.isSameFile(target, p)) throw new FileAlreadyExistsException(name);
                boolean java = Files.isRegularFile(p) && Texts.name(p).endsWith(".java") && name.matches("[\\p{L}_$][\\p{L}\\p{N}_$]*\\.java")
                        && !Files.exists(target);
                if (java && app.workspace().renameClass(p, name.substring(0, name.length() - 5), this::refresh)) return;
                List<FileTab> open = openTabs(p);
                boolean moved = false;
                try {
                    if (!closeAll(open)) return;
                    PathUtil.rename(p, target);
                    moved = true;
                } finally { // auch nach einem Fehler oder Abbruch soll nichts einfach verschwunden sein
                    for (FileTab t : open) {
                        if (app.workspace().tabs().contains(t)) continue;
                        app.workspace().openFile(!moved ? t.file() : t.file().equals(p) ? target : target.resolve(p.relativize(t.file())));
                    }
                }
                refresh();
                if (java) app.workspace().toast("Only the file was renamed. To rename the class with all its uses, open it first and wait until Java is ready.", Tone.INFO);
            } catch (IOException | RuntimeException e) {
                app.workspace().toast("Renaming failed: " + describe(e), Tone.ERROR);
            }
        });
    }

    /** Offene Tabs dieser Datei oder, bei einem Ordner, aller Dateien darin. */
    private List<FileTab> openTabs(Path p) {
        return app.workspace().tabs().stream().filter(FileTab.class::isInstance).map(FileTab.class::cast)
                .filter(t -> t.file().startsWith(p)).toList();
    }

    /**
     * Ein Tab haengt an seinem Pfad: Bliebe er offen, legte das naechste Speichern die alte Datei neu an.
     *
     * @return false, wenn der Nutzer bei einer ungespeicherten Datei abgebrochen hat
     */
    private boolean closeAll(List<FileTab> open) {
        open.forEach(app.workspace()::closeTab);
        return open.stream().noneMatch(app.workspace().tabs()::contains);
    }

    /** Nur einfache Namen, damit niemand versehentlich aus dem Ordner herausschreibt. */
    static Path child(Path folder, String name) throws IOException {
        Path target = folder.resolve(name.trim()).normalize();
        if (name.isBlank() || !folder.equals(target.getParent())) throw new IOException("Invalid name");
        return target;
    }

    private void delete(Path p) {
        if (!app.workspace().confirm("Delete", "Move “" + p.getFileName() + "” to the recycle bin?",
                "Move to recycle bin")) return;
        Async.run(() -> {
            Trash.move(p);
            return null;
        }, x -> refresh(), t -> app.workspace().toast("Deleting failed: " + describe(t), Tone.ERROR));
    }

    private static String describe(Throwable t) {
        if (t instanceof FileAlreadyExistsException) return "That name is already taken";
        return Texts.message(t);
    }

    private void showInSystem(Path p) {
        Async.run(() -> {
            dev.gimbal.ui.Native.outside(p.toString(), () -> {
                if (ShellRegistry.isWindows()) new ProcessBuilder("explorer.exe", "/select," + p).start();
                else java.awt.Desktop.getDesktop().open(PathUtil.folderOf(p).toFile());
            });
            return null;
        }, x -> { }, t -> app.workspace().toast(describe(t), Tone.ERROR));
    }

    private MenuItem pasteImage(Path folder) {
        MenuItem item = Ui.menuItem("Paste image from clipboard", "fth-clipboard", () -> ClipboardImage.paste(app, folder));
        item.setDisable(!ClipboardImage.available());
        return item;
    }

    private ContextMenu menu(Path p) {
        boolean dir = Files.isDirectory(p);
        Path folder = dir ? p : p.getParent();
        ContextMenu m = new ContextMenu();
        m.getItems().addAll(
                Ui.menuItem(dir ? "Go here" : "Open", "fth-corner-down-right", () -> activate(p)),
                Ui.menuItem("New terminal here", "fth-terminal", () -> app.workspace().openTerminal(null, folder)),
                Ui.menuItem("Insert path into terminal", "fth-log-in",
                        () -> app.workspace().currentTerminal().ifPresent(t -> t.insertPath(p))),
                new SeparatorMenuItem(),
                Ui.menuItem("New file …", "fth-file-plus", () -> create(folder, false)),
                Ui.menuItem("New folder …", "fth-folder-plus", () -> create(folder, true)),
                pasteImage(folder),
                new SeparatorMenuItem(),
                Ui.menuItem("Copy path", "fth-copy", () -> Ui.copy(p.toString())),
                Ui.menuItem("Show in file manager", "fth-search", () -> showInSystem(p)),
                new SeparatorMenuItem(),
                Ui.menuItem("Rename …", "fth-edit-2", () -> rename(p)),
                Ui.menuItem("Move to recycle bin", "fth-trash-2", () -> delete(p)));
        int at = 1; // gleich unter "Open"
        for (FileAction a : app.fileActions) if (!dir && a.accepts().test(p)) m.getItems().add(at++, Ui.menuItem(a.title(), a.icon(), () -> a.run().accept(app, p)));
        return m;
    }

    private final class Cell extends TreeCell<Path> {
        private final Label name = new Label();
        private final Label mark = Ui.label("", "git-mark");
        private final HBox box = new HBox(8, name, Ui.spacer(), mark);

        Cell() {
            box.setAlignment(Pos.CENTER_LEFT);
            name.setMinWidth(0);
            name.setGraphicTextGap(8);
            mark.setMinWidth(USE_PREF_SIZE);
            setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !isEmpty()) activate(getItem());
            });
            setOnContextMenuRequested(e -> {
                if (!isEmpty()) menu(getItem()).show(this, e.getScreenX(), e.getScreenY());
            });
            setOnDragDetected(e -> {
                if (isEmpty()) return;
                ClipboardContent c = new ClipboardContent();
                c.putFiles(List.of(getItem().toFile()));
                startDragAndDrop(TransferMode.COPY).setContent(c);
                e.consume();
            });
        }

        @Override
        protected void updateItem(Path p, boolean empty) {
            super.updateItem(p, empty);
            setText(null);
            if (empty || p == null) {
                setGraphic(null);
                return;
            }
            boolean folder = getTreeItem() instanceof FolderItem;
            String icon = folder ? "fth-folder" : FileTypes.icon(p);
            name.setText(Texts.name(p));
            name.setGraphic(Ui.icon(icon, FileTypes.tone(icon)));
            Character m = gitMarks.get(p);
            mark.setText(m == null ? "" : m.toString());
            name.getStyleClass().setAll("label");
            if (p.equals(current)) name.getStyleClass().add("current-file");
            mark.getStyleClass().setAll("label", "git-mark");
            if (m != null) {
                String tone = switch (m) {
                    case 'N', 'A' -> "git-new";
                    case '!', 'D' -> "git-danger";
                    default -> "git-changed";
                };
                name.getStyleClass().add(tone);
                mark.getStyleClass().add(tone);
            }
            setGraphic(box);
        }
    }
}
