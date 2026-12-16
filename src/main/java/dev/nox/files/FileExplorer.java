package dev.nox.files;

import com.sun.jna.platform.FileUtils;
import dev.nox.core.Async;
import dev.nox.ext.AppContext;
import dev.nox.ext.Workspace.Tone;
import dev.nox.git.GitStatus;
import dev.nox.terminal.ShellRegistry;
import dev.nox.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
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
    private final ScrollPane crumbScroll = new ScrollPane(crumbs);
    private final TextField filter = new TextField();
    private final Map<Path, Character> gitMarks = new HashMap<>();
    private Path root;
    private String lastOptions = "";

    public FileExplorer(AppContext app) {
        this.app = app;
        getStyleClass().addAll("side-panel", "explorer");

        crumbScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        crumbScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        crumbScroll.setPannable(true);
        crumbScroll.getStyleClass().add("crumb-scroll");
        crumbs.setAlignment(Pos.CENTER_LEFT);
        crumbs.widthProperty().addListener((o, a, b) -> crumbScroll.setHvalue(1));
        crumbScroll.viewportBoundsProperty().addListener((o, a, b) -> crumbScroll.setHvalue(1));

        filter.setPromptText("Filtern …");
        filter.textProperty().addListener((o, a, b) -> refresh());
        filter.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) filter.clear();
        });
        HBox tools = new HBox(2,
                Ui.iconButton("fth-arrow-up", "Übergeordneter Ordner", this::up),
                Ui.iconButton("fth-home", "Benutzerordner",
                        () -> app.workspace().navigateTo(Path.of(System.getProperty("user.home")))),
                Ui.spacer(),
                Ui.iconButton("fth-file-plus", "Neue Datei", () -> create(selectedFolder(), false)),
                Ui.iconButton("fth-folder-plus", "Neuer Ordner", () -> create(selectedFolder(), true)),
                Ui.iconButton("fth-eye", "Versteckte Dateien ein/aus",
                        () -> app.settings.update(s -> s.files.showHidden = !s.files.showHidden)),
                Ui.iconButton("fth-refresh-cw", "Aktualisieren", this::refresh));
        VBox header = new VBox(6, tools, crumbScroll, filter);
        header.getStyleClass().add("panel-header");
        setTop(header);

        tree.setShowRoot(false);
        tree.setCellFactory(t -> new Cell());
        tree.setOnKeyPressed(e -> {
            TreeItem<Path> item = tree.getSelectionModel().getSelectedItem();
            if (e.getCode() == KeyCode.ENTER && item != null) activate(item.getValue());
            else if (e.getCode() == KeyCode.BACK_SPACE) up();
            else if (e.getCode() == KeyCode.F2 && item != null) rename(item.getValue());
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

    public void show(Path dir) {
        if (dir == null || dir.equals(root)) {
            refresh();
            return;
        }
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
        List<Path> parts = new ArrayList<>();
        for (Path p = root; p != null; p = p.getParent()) parts.add(0, p);
        for (int i = 0; i < parts.size(); i++) {
            Path p = parts.get(i);
            Button b = new Button(p.getFileName() == null ? p.toString() : p.getFileName().toString());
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
        Path dir = item.getValue();
        boolean hidden = app.prefs().files.showHidden;
        String needle = item == tree.getRoot() ? filter.getText().trim().toLowerCase() : "";
        Async.run(() -> list(dir, hidden, needle), entries -> {
            // Ergebnis verwerfen, wenn inzwischen weitergetippt wurde
            boolean stale = item == tree.getRoot() && !needle.equals(filter.getText().trim().toLowerCase());
            if (!stale) merge(item, entries);
        }, t -> merge(item, List.of()));
    }

    private static List<Entry> list(Path dir, boolean hidden, String needle) throws IOException {
        List<Entry> result = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path p : stream) {
                String name = p.getFileName().toString();
                if (!needle.isEmpty() && !name.toLowerCase().contains(needle)) continue;
                if (!hidden && (name.startsWith(".") || isHidden(p))) continue;
                result.add(new Entry(p, Files.isDirectory(p)));
            }
        }
        result.sort(Comparator.comparing((Entry e) -> !e.directory)
                .thenComparing(e -> e.path.getFileName().toString(), String.CASE_INSENSITIVE_ORDER));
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
        if (Files.isDirectory(p)) app.workspace().navigateTo(p);
        else app.workspace().openFile(p);
    }

    private void up() {
        if (root != null && root.getParent() != null) app.workspace().navigateTo(root.getParent());
    }

    private Path selectedFolder() {
        TreeItem<Path> item = tree.getSelectionModel().getSelectedItem();
        if (item == null) return root;
        return Files.isDirectory(item.getValue()) ? item.getValue() : item.getValue().getParent();
    }

    private void create(Path folder, boolean directory) {
        if (folder == null) return;
        app.workspace().prompt(directory ? "Neuer Ordner" : "Neue Datei", "In " + folder, "").ifPresent(name -> {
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
                app.workspace().toast("Anlegen fehlgeschlagen: " + describe(e), Tone.ERROR);
            }
        });
    }

    private void rename(Path p) {
        app.workspace().prompt("Umbenennen", p.toString(), p.getFileName().toString()).ifPresent(name -> {
            try {
                Path target = child(p.getParent(), name);
                // Nur Gross-/Kleinschreibung zu aendern ist erlaubt, eine andere Datei zu ersetzen nicht.
                if (Files.exists(target) && !Files.isSameFile(target, p)) throw new FileAlreadyExistsException(name);
                Files.move(p, target);
                refresh();
            } catch (IOException | RuntimeException e) {
                app.workspace().toast("Umbenennen fehlgeschlagen: " + describe(e), Tone.ERROR);
            }
        });
    }

    /** Nur einfache Namen, damit niemand versehentlich aus dem Ordner herausschreibt. */
    static Path child(Path folder, String name) throws IOException {
        Path target = folder.resolve(name.trim()).normalize();
        if (name.isBlank() || !folder.equals(target.getParent())) throw new IOException("Ungültiger Name");
        return target;
    }

    private void delete(Path p) {
        if (!app.workspace().confirm("Löschen", "„" + p.getFileName() + "“ in den Papierkorb verschieben?",
                "In den Papierkorb")) return;
        Async.run(() -> {
            FileUtils trash = FileUtils.getInstance();
            if (!trash.hasTrash()) throw new IOException("Es gibt keinen Papierkorb");
            trash.moveToTrash(p.toFile());
            return null;
        }, x -> refresh(), t -> app.workspace().toast("Löschen fehlgeschlagen: " + describe(t), Tone.ERROR));
    }

    private static String describe(Throwable t) {
        if (t instanceof FileAlreadyExistsException) return "Der Name ist schon vergeben";
        return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
    }

    private void showInSystem(Path p) {
        Async.run(() -> {
            if (ShellRegistry.isWindows()) new ProcessBuilder("explorer.exe", "/select," + p).start();
            else java.awt.Desktop.getDesktop().open((Files.isDirectory(p) ? p : p.getParent()).toFile());
            return null;
        }, x -> { }, t -> app.workspace().toast(describe(t), Tone.ERROR));
    }

    private ContextMenu menu(Path p) {
        boolean dir = Files.isDirectory(p);
        Path folder = dir ? p : p.getParent();
        ContextMenu m = new ContextMenu();
        m.getItems().addAll(
                item(dir ? "Hierhin wechseln" : "Öffnen", "fth-corner-down-right", () -> activate(p)),
                item("Neues Terminal hier", "fth-terminal", () -> app.workspace().openTerminal(null, folder)),
                item("Pfad ins Terminal einfügen", "fth-log-in",
                        () -> app.workspace().currentTerminal().ifPresent(t -> t.insertPath(p))),
                new SeparatorMenuItem(),
                item("Neue Datei …", "fth-file-plus", () -> create(folder, false)),
                item("Neuer Ordner …", "fth-folder-plus", () -> create(folder, true)),
                new SeparatorMenuItem(),
                item("Pfad kopieren", "fth-copy", () -> {
                    ClipboardContent c = new ClipboardContent();
                    c.putString(p.toString());
                    Clipboard.getSystemClipboard().setContent(c);
                }),
                item("Im Dateimanager zeigen", "fth-search", () -> showInSystem(p)),
                new SeparatorMenuItem(),
                item("Umbenennen …", "fth-edit-2", () -> rename(p)),
                item("In den Papierkorb", "fth-trash-2", () -> delete(p)));
        return m;
    }

    private static MenuItem item(String text, String icon, Runnable action) {
        MenuItem i = new MenuItem(text, Ui.icon(icon));
        i.setOnAction(e -> action.run());
        return i;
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
            name.setText(p.getFileName() == null ? p.toString() : p.getFileName().toString());
            name.setGraphic(Ui.icon(icon, FileTypes.tone(icon)));
            Character m = gitMarks.get(p);
            mark.setText(m == null ? "" : m.toString());
            name.getStyleClass().setAll("label");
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
