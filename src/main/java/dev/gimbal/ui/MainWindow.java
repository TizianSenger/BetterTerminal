package dev.gimbal.ui;

import dev.gimbal.core.Activity;
import dev.gimbal.core.AppCommand;
import dev.gimbal.core.DiskCheck;
import dev.gimbal.core.ProjectGroup;
import dev.gimbal.core.ProjectGroups;
import dev.gimbal.core.AppCommand.Scope;
import dev.gimbal.core.Async;
import dev.gimbal.core.Fuzzy;
import dev.gimbal.core.Settings;
import dev.gimbal.core.TextChange;
import dev.gimbal.core.Texts;
import dev.gimbal.debug.Debugger;
import dev.gimbal.editor.EditorTab;
import dev.gimbal.editor.ProblemsPanel;
import dev.gimbal.editor.WorkspaceEdits;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.FileOpener;
import dev.gimbal.ext.WorkEvents;
import dev.gimbal.ext.Workspace;
import dev.gimbal.files.FileExplorer;
import dev.gimbal.files.FileTypes;
import dev.gimbal.git.GitPanel;
import dev.gimbal.git.GitService;
import dev.gimbal.git.GitStatus;
import dev.gimbal.home.HomeTab;
import dev.gimbal.run.ProjectTask.Kind;
import dev.gimbal.run.RunBar;
import dev.gimbal.run.Runner;
import dev.gimbal.search.SearchPanel;
import dev.gimbal.settings.SettingsTab;
import dev.gimbal.terminal.RunResult;
import dev.gimbal.terminal.ShellProfile;
import dev.gimbal.terminal.TerminalTab;
import dev.gimbal.viewer.MediaTab;
import javafx.animation.PauseTransition;
import javafx.application.HostServices;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.transformation.FilteredList;
import javafx.collections.ObservableList;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Das Hauptfenster: Seitenleisten, Tabs, Git-Leiste, Palette und Hinweise.
 *
 * <p>Die Ansicht laesst sich teilen. Beide Haelften teilen sich eine Tab-Leiste; jede zeigt einen Tab. Der aktive Tab
 * ist der in der Haelfte mit dem Fokus, der in der anderen ist in der Leiste markiert.
 */
public final class MainWindow extends StackPane implements Workspace {
    /** So viel Breite soll dem Inhalt neben den Seitenleisten mindestens bleiben. */
    private static final double MIN_CONTENT = 600;

    private static final double WHEEL_STEP = 30;
    /** Ab dieser Fensterbreite stehen Worte neben den Symbolen zum Starten, Bauen und Testen. */
    private static final double RUN_LABELS = 900;

    private enum Left { EXPLORER, SEARCH }

    private record FailedRun(String command, TerminalTab terminal) {}

    private final AppContext app;
    private final HostServices host;
    private final ObservableList<GimbalTab> tabs = FXCollections.observableArrayList();
    /** Die Tabs des aktiven Space; nur sie stehen in der Leiste. */
    private final FilteredList<GimbalTab> visible = new FilteredList<>(tabs);
    private final Spaces spaces = new Spaces();
    private final SimpleObjectProperty<Path> activeSpace = new SimpleObjectProperty<>(Spaces.HOME);
    private SpaceRail spaceRail;
    private final SpaceGit spaceGit;
    /** Tabs, deren Zustand die Kacheln schon beobachten. */
    private final Set<GimbalTab> watched = new HashSet<>();
    /** Projekte, deren letzter Lauf fehlschlug. */
    private final Map<Path, FailedRun> failedRuns = new HashMap<>();
    private final SimpleObjectProperty<GimbalTab> active = new SimpleObjectProperty<>();
    private final ReadOnlyObjectWrapper<Path> directory = new ReadOnlyObjectWrapper<>();

    private final StackPane[] panes = {new StackPane(), new StackPane()};
    private final GimbalTab[] shown = new GimbalTab[2];
    private final SplitPane split = new SplitPane();
    /** Zuletzt benutzte Tabs zuerst; daraus fuellt sich eine Haelfte, die frei wird. */
    private final Deque<GimbalTab> recent = new ArrayDeque<>();
    /** Merkt sich offene Tabs laufend, damit sie auch einen Absturz ueberstehen. */
    private final PauseTransition saveTabs = new PauseTransition(Duration.seconds(1));
    /** Sichtbare Dateien regelmaessig pruefen: Ein Bericht, den ein Befehl im eigenen Terminal erzeugt, soll auch ohne Fensterwechsel neu erscheinen. */
    private final javafx.animation.Timeline watchShown = new javafx.animation.Timeline(new javafx.animation.KeyFrame(Duration.seconds(2), e -> refreshShown()));
    private boolean rememberTabs;
    /** Was beim Start vorn stand, solange der Nutzer nichts anderes gewaehlt hat; ein spaet geoeffneter Tab darf es ersetzen. */
    private GimbalTab chosenAtStart;
    private int focused;
    /** Angesammelter Weg des Mausrads beim Zoomen. */
    private double wheel;
    private boolean splitOn;
    /** Wo in jeder Haelfte zuletzt der Fokus stand. */
    private final Node[] lastFocus = new Node[2];

    private final VBox center = new VBox();
    /** Zeigt beim Ziehen eines Tabs, in welcher Haelfte er landet. */
    private final Region dropZone = new Region();
    private final ToastLayer toasts = new ToastLayer();
    private final CommandPalette palette = new CommandPalette();
    private final TabStrip strip;
    private final FileExplorer explorer;
    private final SearchPanel search;
    private final StackPane leftContent = new StackPane();
    private Left leftView = Left.EXPLORER;
    private final javafx.scene.control.ToggleButton filesToggle = new javafx.scene.control.ToggleButton("Files");
    private final javafx.scene.control.ToggleButton searchToggle = new javafx.scene.control.ToggleButton("Search");
    private final GitPanel gitPanel;
    private final SlidePanel explorerHolder;
    private final SlidePanel gitHolder;
    private final ProblemsPanel problems;
    private final SlidePanel problemsHolder;
    private final HBox middle;
    /** Tab-Leiste und Run; steht mit den Fensterknoepfen in der Titelleiste, wenn {@link #titleBar} es geschafft hat. */
    private final HBox top;
    private WindowButtons windowButtons;
    private dev.gimbal.theme.NativeFrame frame;
    private final Button sidebarButton;
    private final Button gitButton;
    /** Gerade von Hand geoeffnet: bleibt auch dann offen, wenn es eng ist, bis sich die Fensterbreite aendert. */
    private SlidePanel wanted;
    private final RunBar runBar;
    /** Zuletzt geoeffnete Seitenleiste; die andere weicht zuerst, wenn es eng wird. */
    private boolean gitOpenedLast;
    /** Das Git-Panel bleibt auch ohne Repository offen, weil der Nutzer es hier ausdruecklich geoeffnet hat. */
    private boolean gitWithoutRepository;
    private final QuickOpen quickOpen;
    private final Runner runner;
    private final GroupCommands groupCommands;
    private final Horizon horizon;
    private final ActionRecorder recorder;
    private TerminalTab lastTerminal;

    public MainWindow(AppContext app, HostServices host) {
        this.app = app;
        this.host = host;
        app.attach(this);
        spaceGit = new SpaceGit(app.git, this, this::refreshRail);

        explorer = new FileExplorer(app);
        search = new SearchPanel(app, this::projectRoot);
        leftContent.getChildren().setAll(explorer);
        gitPanel = new GitPanel(app);
        quickOpen = new QuickOpen(app, gitPanel);
        runner = new Runner(app);
        groupCommands = new GroupCommands(app, this, runner, () -> GroupCommands.withoutHome(spaces.all(tabs)));
        app.groups.onChange(this::regroup);
        Settings.Files f = app.prefs().files;
        BorderPane leftBox = new BorderPane(leftContent);
        leftBox.setTop(leftSwitch());
        leftBox.getStyleClass().add("left-box");
        explorerHolder = new SlidePanel(leftBox, SlidePanel.Edge.LEFT, 180, f.explorerWidth,
                w -> app.settings.updateQuietly(s -> s.files.explorerWidth = w));
        gitHolder = new SlidePanel(gitPanel, SlidePanel.Edge.RIGHT, 230, f.gitPanelWidth,
                w -> app.settings.updateQuietly(s -> s.files.gitPanelWidth = w));
        problems = new ProblemsPanel(app, () -> app.commands.run("problems.toggle"));
        problemsHolder = new SlidePanel(problems,
                SlidePanel.Edge.BOTTOM, 90, f.problemsHeight, h -> app.settings.updateQuietly(s -> s.files.problemsHeight = h));
        sidebarButton = Ui.iconButton("fth-sidebar", "Show or hide files and search", () -> showLeft(leftView, true));
        gitButton = Ui.iconButton("fth-git-branch", "Show or hide Git", () -> app.commands.run("git.panel"));
        gitButton.getStyleClass().add("git-toggle");

        strip = new TabStrip(visible, tabs, active, this::closeTab, this::tabMenu, new TabDrop(),
                Ui.iconButton("fth-plus", "New terminal", () -> openTerminal(null, null)), shellMenuButton());
        runBar = new RunBar(app, runner);
        horizon = new Horizon(app);
        for (int i = 0; i < panes.length; i++) {
            int pane = i;
            panes[i].setMinSize(0, 0);
            panes[i].getStyleClass().add("content-pane");
            panes[i].addEventFilter(MouseEvent.MOUSE_PRESSED, e -> focusPane(pane));
            panes[i].addEventFilter(ScrollEvent.SCROLL, e -> {
                if (!e.isControlDown() || e.getDeltaY() == 0 || !(shown[pane] instanceof EditorTab || shown[pane] instanceof TerminalTab)) return;
                e.consume();
                // Ein Touchpad schickt viele kleine Schritte, ein Mausrad einen grossen
                wheel = Math.signum(wheel) == Math.signum(e.getDeltaY()) ? wheel + e.getDeltaY() : e.getDeltaY();
                if (Math.abs(wheel) < WHEEL_STEP) return;
                wheel = 0;
                zoom((int) Math.signum(e.getDeltaY()), shown[pane] instanceof EditorTab);
            });
        }
        split.getItems().setAll(panes[0]);
        split.getStyleClass().add("content-split");
        split.setMinSize(0, 0);
        VBox.setVgrow(split, Priority.ALWAYS);
        center.getChildren().addAll(split, problemsHolder);

        middle = new HBox(explorerHolder, center, gitHolder);
        HBox.setHgrow(center, Priority.ALWAYS);
        center.setMinWidth(0);
        middle.widthProperty().addListener((o, a, b) -> {
            wanted = null;
            arrangePanels(false);
        });
        center.heightProperty().addListener((o, a, b) -> problemsHolder.setLimit(Math.max(90, b.doubleValue() * 0.6)));
        BorderPane root = new BorderPane(middle);
        top = new HBox(strip, runBar);
        top.getStyleClass().add("top-bar");
        HBox.setHgrow(strip, Priority.ALWAYS);
        top.widthProperty().addListener((o, a, b) -> runBar.showLabels(b.doubleValue() >= RUN_LABELS));
        root.setTop(top);
        root.setLeft(rail());
        root.setBottom(horizon);
        setAlignment(toasts, Pos.BOTTOM_RIGHT);
        dropZone.getStyleClass().add("drop-zone");
        dropZone.setManaged(false);
        dropZone.setMouseTransparent(true);
        dropZone.setVisible(false);
        getChildren().addAll(root, dropZone, toasts, palette);

        active.addListener((o, before, now) -> switchTab(now));
        tabs.addListener((ListChangeListener<GimbalTab>) c -> {
            while (c.next()) {
                c.getRemoved().stream().filter(t -> !tabs.contains(t)).forEach(t -> {
                    watched.remove(t);
                    spaces.forget(t);
                    failedRuns.values().removeIf(run -> run.terminal == t);
                });
                for (GimbalTab t : c.getAddedSubList()) {
                    if (!watched.add(t)) continue; // Umsortieren meldet alle Tabs als entfernt und wieder da
                    spaces.assign(t);
                    t.modifiedProperty().addListener((x, a, b) -> refreshRail());
                    t.busyProperty().addListener((x, a, b) -> refreshRail());
                }
            }
            refreshSpaces();
            saveTabsSoon();
        });
        watchShown.setCycleCount(javafx.animation.Animation.INDEFINITE);
        watchShown.play();
        saveTabs.setOnFinished(e -> {
            SavedTabs now = openTabs();
            Async.run(() -> now.save(app.dirs.tabsFile()));
        });
        directory.addListener((o, before, now) -> {
            saveTabsSoon();
            runner.refresh(now);
            horizon.show(active.get(), now);
            gitWithoutRepository = false;
            arrangePanels(true); // ohne Repository tritt das Git-Panel zur Seite
        });
        app.git.statusProperty().addListener((o, before, now) -> {
            refreshShown(); // Branch-Wechsel und Pull aendern auch die Datei, die gerade offen ist
            horizon.show(active.get(), directory.get());
            boolean conflict = now != null && !now.conflicts().isEmpty();
            if (conflict != (before != null && !before.conflicts().isEmpty())) app.work.tell(l -> l.conflict(conflict));
            // Ein frisch angelegtes Repository ist ein neuer Space
            if (now != null && !spaces.all(tabs).contains(now.root())) {
                tabs.forEach(spaces::assign);
                Path space = active.get() == null ? null : spaces.of(active.get());
                if (space != null) activeSpace.set(space);
                refreshSpaces();
            }
        });
        app.settings.onChange(s -> arrangePanels(true));
        app.themes.currentProperty().addListener((o, before, now) -> refreshRail());
        app.lsp.setEditor(edit -> new WorkspaceEdits(app).apply(edit).ok());
        watchIncomingCommits();
        app.lastRun.addListener((o, before, run) -> showRun(run));
        app.debug.stateProperty().addListener((o, before, now) -> {
            if (now != Debugger.State.RUNNING && now != Debugger.State.PAUSED) return;
            problems.showDebug();
            problemsHolder.setOpen(true, true);
        });
        registerCommands();
        recorder = new ActionRecorder(app, active, activeSpace);
        addEventFilter(KeyEvent.KEY_PRESSED, this::onShortcut);
        sceneProperty().addListener((o, before, scene) -> {
            if (scene != null) scene.focusOwnerProperty().addListener((x, a, node) -> keepFocus(node));
        });
    }

    /**
     * Haelt den Inhalt benutzbar: Wird das Fenster schmal, werden die Seitenleisten erst schmaler und
     * verschwinden dann, die zuletzt geoeffnete zuletzt. Wird es wieder breit, kommen sie zurueck.
     */
    private void arrangePanels(boolean animate) {
        Settings.Files f = app.prefs().files;
        double width = middle.getWidth();
        boolean left = f.explorerVisible;
        boolean right = f.gitPanelVisible && (gitWithoutRepository || hasRepository());
        if (width > 0) {
            double room = width - MIN_CONTENT;
            if (left && right && room < explorerHolder.min() + gitHolder.min()) {
                if (gitOpenedLast) left = false;
                else right = false;
            }
            if (left && room < explorerHolder.min() && wanted != explorerHolder) left = false;
            if (right && room < gitHolder.min() && wanted != gitHolder) right = false;
            double both = left && right ? room / 2 : room;
            explorerHolder.setLimit(Math.max(explorerHolder.min(), right ? Math.max(both, room - gitHolder.size()) : room));
            gitHolder.setLimit(Math.max(gitHolder.min(), left ? Math.max(gitHolder.min(), room - explorerHolder.size()) : room));
        }
        explorerHolder.setOpen(left, animate);
        gitHolder.setOpen(right, animate);
        mark(sidebarButton, left);
        mark(gitButton, right);
    }

    private static void mark(Button b, boolean on) {
        b.getStyleClass().remove("on");
        if (on) b.getStyleClass().add("on");
    }

    /** Umschalter oben in der linken Leiste: Dateien oder Suche. */
    private Node leftSwitch() {
        javafx.scene.control.ToggleGroup group = new javafx.scene.control.ToggleGroup();
        filesToggle.setToggleGroup(group);
        searchToggle.setToggleGroup(group);
        filesToggle.setSelected(true);
        Ui.keepOneSelected(group);
        filesToggle.setOnAction(e -> showLeft(Left.EXPLORER, false));
        searchToggle.setOnAction(e -> showLeft(Left.SEARCH, false));
        HBox box = new HBox(2, filesToggle, searchToggle);
        box.getStyleClass().addAll("segmented", "left-switch");
        Motion.glide(box);
        HBox bar = new HBox(box);
        bar.getStyleClass().add("left-switch-bar");
        return bar;
    }

    /** Explorer und Suche teilen sich die linke Leiste. Mit toggle schliesst ein zweiter Klick sie wieder. */
    private void showLeft(Left view, boolean toggle) {
        boolean open = app.prefs().files.explorerVisible && explorerHolder.isOpen();
        gitOpenedLast = false;
        wanted = explorerHolder;
        if (toggle && open && leftView == view) {
            app.settings.update(s -> s.files.explorerVisible = false);
            return;
        }
        leftView = view;
        leftContent.getChildren().setAll(view == Left.SEARCH ? search : explorer);
        (view == Left.SEARCH ? searchToggle : filesToggle).setSelected(true);
        if (open) arrangePanels(false);
        else app.settings.update(s -> s.files.explorerVisible = true);
        if (view == Left.SEARCH) search.focus(null);
    }

    private void toggleGit() {
        gitOpenedLast = true;
        wanted = gitHolder;
        boolean show = !gitHolder.isOpen();
        // Hier ohne Repository ausdruecklich geoeffnet, etwa um eins anzulegen: dann bleibt es da, bis der Ordner wechselt
        gitWithoutRepository = show && !hasRepository();
        if (app.prefs().files.gitPanelVisible == show) arrangePanels(true);
        else app.settings.update(s -> s.files.gitPanelVisible = show);
    }

    /** Liegt der Ordner des aktiven Tabs in einem Git-Repository? Nur ein Blick ins Dateisystem, Git laeuft dafuer nicht. */
    private boolean hasRepository() {
        Path dir = directory.get();
        return dir == null || GitService.findRoot(dir).isPresent();
    }

    /** Erst das Git-Panel zeigen: Dort geht das Menue auf, und dort steht danach das Ergebnis. */
    private void withGit(Runnable action) {
        if (!gitHolder.isOpen()) toggleGit();
        Platform.runLater(action);
    }

    private void searchInProject(boolean replace) {
        showLeft(Left.SEARCH, false);
        if (replace) search.showReplace(true);
        search.focus(active.get() instanceof EditorTab e ? e.selectedText() : null);
    }

    /** Wo die Projektsuche sucht: im Git-Repository, sonst im aktuellen Ordner. */
    private Path projectRoot() {
        // In einer Projektgruppe sucht die Suche in all ihren Ordnern
        Optional<ProjectGroup> group = ProjectGroups.byFile(activeSpace.get()).or(() -> ProjectGroups.containing(directory.get()));
        if (group.isPresent()) return group.get().file();
        GitStatus s = app.git.status();
        return s != null ? s.root() : directory.get();
    }

    /** Der Prompt zeigt den Stand vom letzten Befehl. Neue Commits vom Server sollen trotzdem auffallen. */
    private void watchIncomingCommits() {
        app.git.statusProperty().addListener((o, before, now) -> {
            if (before == null || now == null || !before.root().equals(now.root()) || !before.upstream().equals(now.upstream())) return;
            int fresh = now.incomingCommits() - before.incomingCommits();
            if (fresh > 0) toast(fresh + (fresh == 1 ? " new commit" : " new commits") + " on " + now.upstream(), Tone.INFO);
        });
    }

    private void showRun(RunResult run) {
        if (run.locations().isEmpty()) return;
        problems.showLastRun();
        if (run.fromEditor()) problemsHolder.setOpen(true, true);
        else if (!problemsHolder.isOpen()) {
            String keys = app.commands.displayShortcut("problems.toggle");
            toast(Texts.count(run.locations().size(), "error location", "error locations") + " found in the output."
                    + (keys.isEmpty() ? "" : " Show with " + keys + "."), Tone.INFO);
        }
    }

    private void code(String command) {
        editor(e -> e.command(command));
    }

    private void terminal(String command) {
        if (active.get() instanceof TerminalTab t) t.command(command);
        else toast("Open a terminal first.", Tone.INFO);
    }

    private void editor(Consumer<EditorTab> action) {
        if (active.get() instanceof EditorTab e) action.accept(e);
        else toast("Open a file in the editor first.", Tone.INFO);
    }

    /** Der Hinweis nennt auch das Kuerzel, so lernt man es nebenbei; eigene Belegungen gelten sofort. */
    private Button withShortcut(Button b, String text, String command) {
        Runnable show = () -> {
            String keys = app.commands.displayShortcut(command);
            b.getTooltip().setText(keys.isEmpty() ? text : text + "   " + keys);
        };
        show.run();
        app.settings.onChange(s -> show.run());
        return b;
    }

    private Node rail() {
        spaceRail = new SpaceRail(this::selectSpace, this::spaceMenu,
                sidebarButton, gitButton,
                withShortcut(Ui.iconButton("fth-command", "Commands", () -> app.commands.run("palette.commands")), "Commands", "palette.commands"),
                withShortcut(Ui.iconButton("fth-settings", "Settings", () -> app.commands.run("settings.open")), "Settings", "settings.open"));
        withShortcut(sidebarButton, "Show or hide files and search", "explorer.toggle");
        withShortcut(gitButton, "Show or hide Git", "git.panel");
        refreshRail();
        return spaceRail;
    }

    // ---------------------------------------------------------------- Spaces

    /** Zeigt die Tabs eines Space und holt seinen zuletzt benutzten Tab nach vorn. */
    public void selectSpace(Path space) {
        activeSpace.set(space);
        refreshSpaces();
        Optional<GimbalTab> last = recent.stream().filter(t -> tabs.contains(t) && space.equals(spaces.of(t))).findFirst();
        if (last.isPresent()) {
            active.set(last.get());
        } else if (Spaces.HOME.equals(space)) {
            openTab(new HomeTab(app));
            showDirectory(Path.of(System.getProperty("user.home")));
        }
    }

    @Override
    public void openProject(Path root) {
        if (isProjectOpen(root)) selectSpace(root);
        else openTerminal(null, root);
    }

    @Override
    public boolean isProjectOpen(Path root) {
        return spaces.all(tabs).contains(root);
    }

    public Path activeSpace() {
        return activeSpace.get();
    }

    private void refreshSpaces() {
        if (!spaces.all(tabs).contains(activeSpace.get())) activeSpace.set(Spaces.HOME);
        Path shown = activeSpace.get();
        visible.setPredicate(t -> spaces.shows(t, shown));
        spaceGit.watch(spaces.all(tabs));
        refreshRail();
    }

    private void refreshRail() {
        if (spaceRail == null) return;
        boolean dark = app.themes.current().dark();
        spaceRail.show(spaces.all(tabs), activeSpace.get(), space -> app.projectColors.of(space, dark), space -> {
            List<GimbalTab> own = tabs.stream().filter(t -> space.equals(spaces.of(t))).toList();
            return new SpaceRail.State(own.size(), own.stream().anyMatch(t -> t.busyProperty().get()),
                    own.stream().anyMatch(t -> t.modifiedProperty().get()), spaceGit.of(space).orElse(null),
                    failedRuns.containsKey(space) ? failedRuns.get(space).command : "", spaceGit.repos(space));
        });
    }

    private ContextMenu spaceMenu(Path space) {
        ContextMenu m = new ContextMenu();
        Path dir = Spaces.HOME.equals(space) ? Path.of(System.getProperty("user.home")) : space;
        FailedRun failed = failedRuns.get(space);
        if (failed != null) {
            m.getItems().add(Ui.menuItem("Show failed “" + Texts.shorten(failed.command, 30) + "”", "fth-alert-circle", () -> bringToFront(failed.terminal)));
            m.getItems().add(Ui.menuItem("Dismiss", "fth-check", () -> {
                failedRuns.remove(space);
                refreshRail();
            }));
            m.getItems().add(new SeparatorMenuItem());
        }
        m.getItems().add(Ui.menuItem("New terminal here", "fth-terminal", () -> openTerminal(null, dir)));
        if (!Spaces.HOME.equals(space)) {
            m.getItems().add(Ui.menuItem("Close all tabs of " + Spaces.name(space), "fth-x", () -> {
                for (GimbalTab t : List.copyOf(tabs)) {
                    if (space.equals(spaces.of(t))) closeTab(t);
                }
            }));
        }
        return m;
    }

    /** Naechster oder voriger Space in der Leiste. */
    private void cycleSpace(int by) {
        List<Path> all = spaces.all(tabs);
        selectSpace(all.get(Math.floorMod(all.indexOf(activeSpace.get()) + by, all.size())));
    }

    private Button shellMenuButton() {
        Button b = Ui.iconButton("fth-chevron-down", "Other shell", () -> {});
        b.setOnAction(e -> {
            ContextMenu menu = new ContextMenu();
            for (ShellProfile p : app.shells.all()) {
                MenuItem i = new MenuItem(p.name(), Ui.icon(p.icon()));
                i.setMnemonicParsing(false);
                i.setOnAction(x -> openTerminal(p, null));
                menu.getItems().add(i);
            }
            menu.show(b, Side.BOTTOM, 0, 4);
        });
        return b;
    }

    private ContextMenu tabMenu(GimbalTab tab) {
        ContextMenu m = new ContextMenu();
        m.getItems().add(Ui.menuItem(paneOf(tab) >= 0 && splitOn ? "Move to other side" : "Open to the side", "fth-columns",
                () -> toOtherSide(tab)));
        if (splitOn) m.getItems().add(Ui.menuItem("Close split", "fth-square", this::unsplit));
        m.getItems().add(new SeparatorMenuItem());
        m.getItems().add(Ui.menuItem("Close", "fth-x", () -> closeTab(tab)));
        m.getItems().add(Ui.menuItem("Close others", "fth-x-square", () -> {
            for (GimbalTab t : List.copyOf(tabs)) {
                if (t != tab) closeTab(t);
            }
        }));
        return m;
    }

    private void registerCommands() {
        add("tab.new", "New terminal", "fth-plus", "Ctrl+Shift+T", () -> openTerminal(null, null));
        add("tab.close", "Close tab", "fth-x", "Ctrl+Shift+W", () -> closeTab(active.get()));
        add("tab.next", "Next tab", "fth-arrow-right", "Ctrl+Tab", () -> cycle(1));
        add("tab.previous", "Previous tab", "fth-arrow-left", "Ctrl+Shift+Tab", () -> cycle(-1));
        add("palette.commands", "Command palette", "fth-command", "Ctrl+Shift+P",
                () -> openPalette("Search commands", quickOpen.commands(active.get() instanceof MediaCommands.Target m && m.editing())));
        add("palette.folders", "Go to folder", "fth-corner-down-right", "Ctrl+Shift+O",
                () -> openPalette("Search folders or type a path", quickOpen.folders(directory.get())));
        add("file.find", "Find file", "fth-file", "Ctrl+P", () -> {
            Path base = quickOpen.fileRoot(directory.get());
            if (base != null) openPalette("Find a file in " + base, quickOpen.files(base));
        });
        add("search.project", "Search in project", "fth-search", "Ctrl+Shift+F", () -> searchInProject(false));
        add("search.replace", "Replace in project", "fth-repeat", "Ctrl+Shift+R", () -> searchInProject(true));
        add("file.saveAll", "Save all files", "fth-save", "", this::saveAll);
        add("file.run", "Run current file", "fth-play", "F5", () -> {
            if (app.debug.paused()) app.debug.resume(); // wie in VS Code
            else editor(EditorTab::run);
        });
        add("home.open", "Home", "fth-home", "Ctrl+Shift+H", () -> openTab(new HomeTab(app)));
        add("settings.open", "Settings", "fth-settings", "Ctrl+Comma", () -> openTab(new SettingsTab(app)));
        add("companion.toggle", "Companion: show or hide", "fth-smile", "",
                () -> app.settings.update(s -> s.companion.enabled = !s.companion.enabled));
        add("companion.settings", "Companion: settings", "fth-sliders", "", () -> openSettings("Companion"));
        add("explorer.toggle", "Toggle explorer", "fth-sidebar", "Ctrl+Shift+E", () -> showLeft(Left.EXPLORER, true));
        add("git.panel", "Toggle Git panel", "fth-git-branch", "Ctrl+Shift+G", this::toggleGit);
        add("git.resolve", "Git: resolve conflicts in this file", "fth-git-merge", "", this::resolveConflicts);
        add("git.branch", "Git: switch branch", "fth-git-merge", "Ctrl+Shift+B", () -> {
            if (app.git.status() == null) toast("This is not a Git repository.", Tone.INFO);
            else openPalette("Choose branch", quickOpen.branches(app.git.status()));
        });
        add("git.fetch", "Git: fetch", "fth-refresh-cw", "", gitPanel::fetch);
        add("git.pull", "Git: pull", "fth-download", "", gitPanel::pull);
        add("git.push", "Git: push", "fth-upload", "", gitPanel::push);
        add("git.stash", "Git: stash changes", "fth-archive", "", gitPanel::stash);
        add("git.rebase", "Git: rebase onto …", "fth-git-merge", "", () -> withGit(gitPanel::rebase));
        add("git.cherryPick", "Git: cherry-pick from …", "fth-corner-left-down", "", () -> withGit(gitPanel::cherryPick));
        add("git.continue", "Git: continue merge, rebase or cherry-pick", "fth-play", "", () -> gitPanel.step(GitService.Step.CONTINUE));
        add("git.abort", "Git: abort merge, rebase or cherry-pick", "fth-x", "", () -> gitPanel.step(GitService.Step.ABORT));
        add("problems.toggle", "Toggle problems", "fth-alert-triangle", "Ctrl+Shift+M",
                () -> problemsHolder.setOpen(!problemsHolder.isOpen(), true));

        add("group.create", "Project group: create from open projects", "fth-layers", "", () -> groupCommands.create());
        add("group.open", "Project group: open …", "fth-layers", "", () -> groupCommands.chooseAndOpen());
        add("group.add", "Project group: add folder …", "fth-folder-plus", "", () -> groupCommands.addFolder());
        add("group.close", "Project group: close", "fth-x-square", "", () -> groupCommands.close());
        add("group.edit", "Project group: edit file", "fth-edit-3", "", () -> groupCommands.editFile());
        add("group.runAll", "Project group: run all", "fth-play-circle", "", () -> groupCommands.runAll());
        add("group.pullAll", "Project group: pull all repositories", "fth-download", "", () -> groupCommands.pullAll());
        add("run.run", "Run: start project", "fth-play", "Shift+F10", () -> runner.run(Kind.RUN));
        add("run.build", "Run: build project", "fth-package", "Ctrl+F9", () -> runner.run(Kind.BUILD));
        add("run.test", "Run: test project", "fth-check-circle", "Ctrl+Shift+F10", () -> runner.run(Kind.TEST));
        add("run.choose", "Run: choose task …", "fth-list", "Alt+Shift+F10", runner::choose);
        add("run.again", "Run: repeat last task", "fth-rotate-ccw", "Ctrl+F5", runner::again);
        add("run.testHere", "Run: test at cursor", "fth-check-circle", "", () -> {
            if (active.get() instanceof EditorTab e) e.runTestAtCursor();
            else toast("Open a test file first.", Tone.INFO);
        });
        add("run.stop", "Run: stop", "fth-square", "Ctrl+F2", runner::stop);

        add("debug.start", "Debug: start program", "fth-crosshair", "Shift+F9",
                () -> app.debug.start(active.get() instanceof EditorTab e && Debugger.canDebug(e.file()) ? e.file() : null));
        add("debug.breakpoint", "Debug: toggle breakpoint", "fth-circle", "F9", Scope.EDITOR, () -> code("breakpoint"));
        add("debug.condition", "Debug: stop here only if …", "fth-filter", "Alt+F9", Scope.EDITOR, () -> code("condition"));
        add("debug.clear", "Debug: remove all breakpoints", "fth-x-circle", "", app.breakpoints::clear);
        add("debug.continue", "Debug: continue", "fth-play", "Ctrl+F8", app.debug::resume);
        add("debug.over", "Debug: step over", "fth-corner-up-right", "F10", app.debug::over);
        add("debug.into", "Debug: step into", "fth-corner-right-down", "F11", app.debug::into);
        add("debug.out", "Debug: step out", "fth-corner-left-up", "Shift+F11", app.debug::out);
        add("debug.stop", "Debug: stop", "fth-square", "Shift+F5", app.debug::stop);
        add("debug.attach", "Debug: attach to a running program …", "fth-link", "", app.debug::attach);

        add("space.next", "Spaces: next project", "fth-chevrons-down", "Ctrl+Page Down", () -> cycleSpace(1));
        add("space.previous", "Spaces: previous project", "fth-chevrons-up", "Ctrl+Page Up", () -> cycleSpace(-1));
        add("view.bottomBar", "View: show or hide bottom bar", "fth-credit-card", "",
                () -> app.settings.update(s -> s.window.bottomBar = !s.window.bottomBar));
        add("view.vim", "View: Vim mode on or off", "fth-terminal", "Alt+Shift+V", () -> {
            app.settings.update(s -> s.editor.vim = !s.editor.vim);
            toast(app.prefs().editor.vim ? "Vim mode is on." : "Vim mode is off.", Tone.INFO);
        });
        add("view.split", "View: split or join", "fth-columns", "Alt+Shift+D", () -> {
            if (splitOn) unsplit();
            else split(null);
        });
        add("view.focusOther", "View: switch to other side", "fth-repeat", "F6", () -> {
            if (splitOn) focusPane(1 - focused);
            else toast("The view is not split. Split it with " + app.commands.displayShortcut("view.split") + ".", Tone.INFO);
        });
        add("view.moveOther", "View: move tab to other side", "fth-shuffle", "Alt+Shift+M", () -> {
            if (active.get() != null) toOtherSide(active.get());
        });

        add("image.paste", "Image: new file from the clipboard", "fth-clipboard", "", () -> ClipboardImage.paste(app, directory.get()));
        MediaCommands.register(app, active);
        add("help.actions", "Help: show recent actions", "fth-list", "", this::showActions);

        Scope ed = Scope.EDITOR;
        add("editor.save", "Editor: save", "fth-save", "Ctrl+S", ed, () -> code("save"));
        add("editor.find", "Editor: find", "fth-search", "Ctrl+F", ed, () -> code("find"));
        add("editor.replace", "Editor: replace", "fth-repeat", "Ctrl+H", ed, () -> code("replace"));
        add("editor.line", "Editor: go to line", "fth-hash", "Ctrl+G", ed, () -> code("line"));
        add("editor.complete", "Editor: show suggestions", "fth-zap", "Ctrl+Space", ed, () -> code("complete"));
        add("editor.duplicate", "Editor: duplicate line or selection", "fth-copy", "Ctrl+D", ed, () -> code("duplicate"));
        add("editor.comment", "Editor: toggle comment", "fth-message-square", commentKey(), ed, () -> code("comment"));
        add("editor.fold", "Editor: fold or unfold", "fth-minimize-2", "Ctrl+Shift+Minus", ed, () -> code("fold"));
        add("editor.foldAll", "Editor: fold all", "fth-minimize", "", ed, () -> code("foldAll"));
        add("editor.unfoldAll", "Editor: unfold all", "fth-maximize", "", ed, () -> code("unfoldAll"));
        add("editor.moveUp", "Editor: move line up", "fth-arrow-up", "Alt+Up", ed, () -> code("moveUp"));
        add("editor.moveDown", "Editor: move line down", "fth-arrow-down", "Alt+Down", ed, () -> code("moveDown"));
        add("code.actions", "Code: fixes and refactorings", "fth-tool", "Alt+Enter", ed, () -> code("actions"));
        add("code.rename", "Code: rename symbol", "fth-edit-2", "F2", ed, () -> code("rename"));
        add("code.definition", "Code: go to definition", "fth-corner-down-right", "F12", ed, () -> code("definition"));
        add("code.references", "Code: find usages", "fth-list", "Shift+F12", ed, () -> code("references"));
        add("code.symbols", "Code: go to symbol", "fth-hash", "Ctrl+Shift+S", ed, () -> code("symbols"));
        add("code.format", "Code: format", "fth-align-left", "Shift+Alt+F", ed, () -> code("format"));
        add("code.imports", "Code: organize imports", "fth-package", "Shift+Alt+O", ed, () -> code("imports"));
        add("code.next", "Code: next problem", "fth-chevrons-down", "F8", ed, () -> code("next"));
        add("code.previous", "Code: previous problem", "fth-chevrons-up", "Shift+F8", ed, () -> code("previous"));
        add("code.restart", "Code: restart language servers", "fth-refresh-cw", "", () -> app.lsp.restart());

        add("terminal.previous", "Terminal: previous command", "fth-arrow-up", "Ctrl+Up", Scope.TERMINAL, () -> terminal("previous"));
        add("terminal.next", "Terminal: next command", "fth-arrow-down", "Ctrl+Down", Scope.TERMINAL, () -> terminal("next"));
        add("terminal.again", "Terminal: run command again", "fth-rotate-ccw", "Ctrl+Shift+R", Scope.TERMINAL, () -> terminal("again"));
        add("terminal.copyOutput", "Terminal: copy output of command", "fth-clipboard", "Ctrl+Shift+Y", Scope.TERMINAL, () -> terminal("copyOutput"));
        add("terminal.find", "Terminal: find", "fth-search", "Ctrl+Shift+F", Scope.TERMINAL, () -> {
            if (active.get() instanceof TerminalTab t) t.openSearch();
        });
        add("font.bigger", "Larger font", "fth-zoom-in", "Ctrl+Plus", () -> zoom(1));
        add("font.smaller", "Smaller font", "fth-zoom-out", "Ctrl+Minus", () -> zoom(-1));
        add("font.reset", "Reset font size", "fth-type", "Ctrl+0", () -> zoom(0));
    }

    private void showActions() {
        Path log = app.actions.file();
        Async.run(() -> {
            app.actions.flush();
            return Files.isRegularFile(log);
        }, there -> {
            if (there) openAsText(log);
            else toast("No actions recorded yet. Turn the log on in Settings, Appearance.", Tone.INFO);
        });
    }

    /** Auf deutschen Tastaturen liegt der Kommentar auf #, sonst auf /. */
    private static String commentKey() {
        return "de".equals(Locale.getDefault().getLanguage()) ? "Ctrl+Number Sign" : "Ctrl+Slash";
    }

    private void add(String id, String title, String icon, String shortcut, Runnable action) {
        add(id, title, icon, shortcut, Scope.GLOBAL, action);
    }

    private void add(String id, String title, String icon, String shortcut, Scope scope, Runnable action) {
        app.commands.register(new AppCommand(id, title, icon, shortcut, scope, action));
    }

    private void onShortcut(KeyEvent e) {
        app.work.tell(WorkEvents.Listener::typed);
        if (palette.isVisible()) return;
        Node focus = getScene().getFocusOwner();
        // In den Einstellungen wird gerade ein neues Kuerzel aufgenommen
        if (focus != null && focus.getProperties().get("gimbal.capturing") instanceof boolean[] c && c[0]) return;
        if (active.get() instanceof EditorTab editor && editor.vimWants(e)) return;
        if (app.prefs().editor.vim && moveInList(e, focus)) return;
        app.commands.match(e, context(focus)).ifPresent(c -> {
            e.consume();
            app.commands.run(c);
        });
    }

    /** Im Vim-Modus gehen j, k, h, l, g und G auch im Explorer und in Listen. */
    private static boolean moveInList(KeyEvent e, Node focus) {
        if (!(focus instanceof ListView<?> || focus instanceof TreeView<?>) || e.isControlDown() || e.isAltDown() || e.isMetaDown()) return false;
        KeyCode to = switch (e.getCode()) {
            case J -> KeyCode.DOWN;
            case K -> KeyCode.UP;
            case H -> KeyCode.LEFT;
            case L -> KeyCode.RIGHT;
            case G -> e.isShiftDown() ? KeyCode.END : KeyCode.HOME;
            default -> null;
        };
        if (to == null) return false;
        e.consume();
        focus.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", to, false, false, false, false));
        return true;
    }

    /** Wo der Fokus steht: im Editor oder Terminal des aktiven Tabs, sonst nirgends Besonderes. */
    private Scope context(Node focus) {
        GimbalTab tab = active.get();
        if (tab == null || !inside(focus, tab.content())) return null;
        if (tab instanceof EditorTab) return Scope.EDITOR;
        if (tab instanceof TerminalTab) return Scope.TERMINAL;
        // In Textfeldern wird getippt, dort sind Buchstaben keine Befehle
        if (tab instanceof MediaCommands.Target m && m.editing() && !(focus instanceof javafx.scene.control.TextInputControl)) return Scope.MEDIA;
        return null;
    }

    private static boolean inside(Node node, Node parent) {
        for (Node n = node; n != null; n = n.getParent()) {
            if (n == parent) return true;
        }
        return false;
    }

    private void openSettings(String page) {
        openTab(new SettingsTab(app));
        if (active.get() instanceof SettingsTab t) t.select(page);
    }

    private void openPalette(String placeholder, Function<String, List<PaletteItem>> provider) {
        palette.open(placeholder, provider, () -> {
            if (active.get() != null) active.get().onShown();
        });
    }

    private void zoom(int by) {
        zoom(by, active.get() instanceof EditorTab);
    }

    private void zoom(int by, boolean editor) {
        app.settings.update(s -> {
            double size = editor ? s.editor.fontSize : s.terminal.fontSize;
            size = by == 0 ? 14 : Math.max(8, Math.min(32, size + by));
            if (editor) s.editor.fontSize = size;
            else s.terminal.fontSize = size;
        });
    }

    // ---------------------------------------------------------------- Tabs

    public void openInitialTabs() {
        String start = app.prefs().terminal.startDirectory;
        Path dir = Path.of(System.getProperty("user.home"));
        try {
            if (!start.isBlank() && Files.isDirectory(Path.of(start))) dir = Path.of(start);
        } catch (InvalidPathException e) {
            toast("The start folder in the settings is invalid.", Tone.WARNING);
        }
        showDirectory(dir);
        GimbalTab last = app.prefs().window.restoreTabs ? restoreTabs() : null;
        restoreDrafts();
        if (app.prefs().window.openHomeOnStart) {
            GimbalTab home = new HomeTab(app);
            tabs.add(0, home);
            active.set(home);
        } else if (last != null) {
            active.set(last);
        } else {
            openTerminal(null, dir);
        }
        chosenAtStart = active.get();
        rememberTabs = true;
        saveTabsSoon();
    }

    /** Oeffnet die Tabs vom letzten Mal, ohne sie zu zeigen. @return der zuletzt aktive, null = keiner */
    private GimbalTab restoreTabs() {
        SavedTabs saved = SavedTabs.load(app.dirs.tabsFile());
        // Alle Orte gleichzeitig pruefen und nur kurz warten: Antwortet ein Netzlaufwerk nicht, kommt sein Tab spaeter
        List<CompletableFuture<DiskCheck.Kind>> checks = new ArrayList<>();
        for (SavedTabs.Entry e : saved.tabs()) checks.add(where(e).map(DiskCheck::ask).orElse(CompletableFuture.completedFuture(DiskCheck.Kind.MISSING)));
        long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(DiskCheck.WAIT_MS);
        GimbalTab last = null;
        for (int i = 0; i < saved.tabs().size(); i++) {
            SavedTabs.Entry entry = saved.tabs().get(i);
            DiskCheck.Kind kind = DiskCheck.quick(checks.get(i), Math.max(0, TimeUnit.NANOSECONDS.toMillis(end - System.nanoTime())));
            if (kind == null) {
                restoreLater(entry, checks.get(i), i == saved.active());
                continue;
            }
            GimbalTab tab = restore(entry, kind);
            if (tab == null) continue;
            tabs.add(tab);
            recent.addLast(tab);
            if (last == null || i == saved.active()) last = tab;
        }
        if (last != null) {
            recent.remove(last);
            recent.addFirst(last);
        }
        return last;
    }

    /** Ungespeichertes nach einem Absturz, auch wenn die Datei fehlt oder Tabs sonst nicht wiederkommen. */
    private void restoreDrafts() {
        List<Path> drafts = app.drafts.files();
        for (Path f : drafts) {
            if (tabs.stream().anyMatch(t -> FileTab.keyOf(f).equals(t.key()))) continue;
            GimbalTab tab = new EditorTab(app, f);
            tabs.add(tab);
            recent.addLast(tab);
        }
        if (!drafts.isEmpty()) {
            toast("Unsaved changes from last time are back in " + (drafts.size() == 1 ? Texts.name(drafts.get(0)) : drafts.size() + " files") + ".", Tone.INFO);
        }
    }

    private static Optional<Path> where(SavedTabs.Entry e) {
        try {
            return Optional.of(Path.of(e.path()));
        } catch (InvalidPathException x) {
            return Optional.empty();
        }
    }

    /** Null, wenn es den Ort nicht mehr gibt. */
    private GimbalTab restore(SavedTabs.Entry e, DiskCheck.Kind kind) {
        Optional<Path> path = where(e);
        if (path.isEmpty()) return null;
        if (!e.shell().isEmpty()) {
            ShellProfile shell = app.shells.resolve(e.shell());
            return shell.startsInsideLinux(path.get()) || kind == DiskCheck.Kind.DIRECTORY ? createTerminal(shell, path.get()) : null;
        }
        return kind == DiskCheck.Kind.FILE ? createFileTab(path.get()) : null;
    }

    /** Das Laufwerk antwortet langsam: Der Tab kommt dazu, sobald es da ist, und die Leiste unten sagt, worauf Gimbal wartet. */
    private void restoreLater(SavedTabs.Entry e, CompletableFuture<DiskCheck.Kind> check, boolean wasActive) {
        Path path = where(e).orElseThrow();
        Activity.Task waiting = app.activity.start("Waiting for " + DiskCheck.drive(path) + " to reopen " + Texts.name(path) + " …");
        check.thenAccept(kind -> Platform.runLater(() -> {
            GimbalTab tab = tabs.stream().anyMatch(t -> t instanceof FileTab f && FileTab.keyOf(path).equals(f.key())) ? null : restore(e, kind);
            if (tab == null) {
                waiting.failed("Couldn't reopen " + Texts.name(path) + ", " + DiskCheck.drive(path) + " is not reachable");
                return;
            }
            tabs.add(tab);
            recent.addLast(tab);
            waiting.done("Reopened " + Texts.name(path));
            // Er war zuletzt vorn, und vorn steht noch, was Gimbal beim Start ersatzweise gewaehlt hat: dann kommt er
            // wieder nach vorn. Hat der Nutzer inzwischen selbst etwas angeklickt, bleibt es dabei.
            if (wasActive && !app.prefs().window.openHomeOnStart && active.get() == chosenAtStart) active.set(tab);
        }));
    }

    private void saveTabsSoon() {
        if (rememberTabs) saveTabs.playFromStart();
    }

    private SavedTabs openTabs() {
        List<SavedTabs.Entry> entries = new ArrayList<>();
        int current = -1;
        for (GimbalTab t : tabs) {
            SavedTabs.Entry entry = null;
            if (t instanceof TerminalTab x) entry = new SavedTabs.Entry(x.directory().map(Path::toString).orElse(""), x.profile().id());
            // Musik und Video wuerden beim Start von selbst losspielen
            else if (t instanceof FileTab f && !(t instanceof MediaTab)) entry = new SavedTabs.Entry(f.file().toString(), "");
            if (entry == null) continue;
            if (t == active.get()) current = entries.size();
            entries.add(entry);
        }
        return new SavedTabs(entries, current);
    }

    private void switchTab(GimbalTab now) {
        if (now == null) {
            if (shown[focused] != null) shown[focused].onHidden();
            show(focused, null);
            return;
        }
        if (now == shown[focused]) {
            activated(now, false);
            return;
        }
        if (splitOn && now == shown[1 - focused]) {
            focused = 1 - focused;
            markFocus();
            activated(now, false);
            return;
        }
        if (shown[focused] != null) shown[focused].onHidden();
        show(focused, now);
        activated(now, true);
    }

    private void activated(GimbalTab now, boolean fresh) {
        recent.remove(now);
        recent.addFirst(now);
        runner.setFile(now instanceof EditorTab e && e.canRun() ? new Runner.FileRun(Texts.name(e.file()), e.file(), e::run) : null);
        Path space = spaces.of(now);
        if (space != null && !space.equals(activeSpace.get())) {
            activeSpace.set(space);
            refreshSpaces();
        }
        if (now instanceof TerminalTab t) lastTerminal = t;
        else if (fresh) Ui.reveal(now.content(), 8, 0);
        now.directory().ifPresent(this::setDirectory);
        explorer.follow(now instanceof FileTab f ? f.file() : null);
        horizon.show(now, directory.get());
        now.onShown();
    }

    /** Zeigt den Tab in einer Haelfte; aus der anderen verschwindet er dabei von selbst. */
    private void show(int pane, GimbalTab tab) {
        shown[pane] = tab;
        if (tab == null) panes[pane].getChildren().clear();
        else panes[pane].getChildren().setAll(tab.content());
        markFocus();
    }

    private void markFocus() {
        for (int i = 0; i < panes.length; i++) {
            panes[i].getStyleClass().remove("focused-pane");
            if (splitOn && i == focused) panes[i].getStyleClass().add("focused-pane");
        }
        strip.setBeside(splitOn ? shown[1 - focused] : null);
    }

    private int paneOf(GimbalTab tab) {
        if (tab == null) return -1;
        if (shown[0] == tab) return 0;
        return splitOn && shown[1] == tab ? 1 : -1;
    }

    /**
     * Die Haelfte wechselt nur per Klick oder Befehl. Holt sich ein Tab nebenan den Fokus selbst, etwa ein
     * Terminal beim Start, geht er zurueck; sonst landete das Tippen dort, wo man nicht hinschaut.
     */
    private void keepFocus(Node node) {
        if (!splitOn || node == null) return;
        if (inside(node, panes[focused])) {
            lastFocus[focused] = node;
        } else if (inside(node, panes[1 - focused])) {
            int pane = focused;
            Node back = lastFocus[pane];
            Platform.runLater(() -> {
                if (!splitOn || focused != pane) return;
                if (back != null && inside(back, panes[pane])) back.requestFocus();
                else if (active.get() != null) active.get().onShown();
            });
        }
    }

    private void focusPane(int pane) {
        if (!splitOn || pane == focused || shown[pane] == null) return;
        focused = pane;
        markFocus();
        active.set(shown[pane]);
    }

    /** Zuletzt benutzter Tab, der gerade nicht zu sehen ist. */
    private Optional<GimbalTab> recentHidden() {
        return recent.stream().filter(t -> tabs.contains(t) && paneOf(t) < 0).findFirst();
    }

    /**
     * Teilt die Ansicht. Rechts erscheint der angegebene Tab, sonst der zuletzt benutzte andere, sonst ein neues
     * Terminal; dort liegt danach der Fokus.
     */
    public void split(GimbalTab right) {
        if (splitOn) return;
        GimbalTab tab = right != null && right != shown[0] ? right : recentHidden().orElse(null);
        if (tab == null) tab = createTerminal(null, directory.get());
        if (!tabs.contains(tab)) tabs.add(tabs.indexOf(shown[0]) + 1, tab);
        splitOn = true;
        focused = 0;
        split.getItems().setAll(panes[0], panes[1]);
        split.setDividerPositions(0.5);
        show(1, tab);
        focused = 1;
        markFocus();
        if (active.get() == tab) activated(tab, true);
        else active.set(tab);
    }

    /** Hebt die Teilung auf; sichtbar bleibt der Tab der aktiven Haelfte. */
    public void unsplit() {
        if (!splitOn) return;
        GimbalTab keep = shown[focused];
        GimbalTab gone = shown[1 - focused];
        splitOn = false;
        if (gone != null && gone != keep) gone.onHidden();
        shown[1] = null;
        focused = 0;
        show(0, keep);
        panes[1].getChildren().clear();
        split.getItems().setAll(panes[0]);
        markFocus();
        if (keep == null) return;
        if (active.get() == keep) keep.onShown();
        else active.set(keep);
    }

    public boolean isSplit() {
        return splitOn;
    }

    /** Ohne Teilung: teilen, mit dem Tab rechts. Geteilt: die Haelften tauschen ihren Tab bzw. er wandert hinueber. */
    private void toOtherSide(GimbalTab tab) {
        if (!tabs.contains(tab)) return;
        if (!splitOn) {
            GimbalTab stay = tab == shown[0] ? recentHidden().orElse(null) : shown[0];
            if (stay == null) {
                toast("Open a second tab first, then it can go to the other side.", Tone.INFO);
                return;
            }
            if (tab == shown[0]) {
                tab.onHidden();
                show(0, stay);
                stay.onShown();
            }
            split(tab);
            return;
        }
        int from = paneOf(tab);
        if (from < 0) {
            // Ein verdeckter Tab kommt in die Haelfte ohne Fokus
            int other = 1 - focused;
            shown[other].onHidden();
            show(other, tab);
            focusPane(other);
            return;
        }
        int to = 1 - from;
        GimbalTab displaced = shown[to];
        if (displaced == null) return;
        show(to, tab);
        show(from, displaced);
        displaced.onShown();
        focused = to;
        markFocus();
        if (active.get() == tab) activated(tab, false);
        else active.set(tab);
    }

    /** Ziehen und Ablegen von Tabs auf eine Haelfte der Ansicht. */
    private final class TabDrop implements TabStrip.DropTarget {
        @Override
        public void over(GimbalTab tab, double x, double y) {
            int side = dropSide(x, y);
            if (side < 0) {
                dropZone.setVisible(false);
                return;
            }
            Bounds area = split.localToScene(split.getLayoutBounds());
            Bounds b = splitOn ? panes[side].localToScene(panes[side].getLayoutBounds())
                    : new BoundingBox(area.getMinX() + side * area.getWidth() / 2, area.getMinY(), area.getWidth() / 2, area.getHeight());
            Bounds local = sceneToLocal(b);
            dropZone.resizeRelocate(local.getMinX(), local.getMinY(), local.getWidth(), local.getHeight());
            dropZone.setVisible(true);
        }

        @Override
        public void drop(GimbalTab tab, GimbalTab previous, double x, double y) {
            dropZone.setVisible(false);
            int side = dropSide(x, y);
            if (side < 0 || !tabs.contains(tab)) return;
            // Das Anklicken hat den Tab schon in die aktive Haelfte geholt; dort gehoert wieder der vorige hin.
            if (previous != null && previous != tab && tabs.contains(previous) && paneOf(previous) < 0 && shown[focused] == tab) {
                tab.onHidden();
                show(focused, previous);
            }
            placeTab(tab, side);
        }

        @Override
        public void cancel() {
            dropZone.setVisible(false);
        }
    }

    /** 0 = linke, 1 = rechte Haelfte, -1 = nicht ueber dem Inhalt. */
    private int dropSide(double x, double y) {
        Bounds area = split.localToScene(split.getLayoutBounds());
        if (!area.contains(x, y)) return -1;
        double middle = splitOn ? panes[0].localToScene(panes[0].getLayoutBounds()).getMaxX() : area.getMinX() + area.getWidth() / 2;
        return x < middle ? 0 : 1;
    }

    /** Legt den Tab in eine Haelfte und teilt die Ansicht, wenn noetig. Danach hat er den Fokus. */
    public void placeTab(GimbalTab tab, int side) {
        if (!tabs.contains(tab)) return;
        if (!splitOn) {
            GimbalTab other = tab == shown[0] ? recentHidden().orElse(null) : shown[0];
            if (other == null) {
                openTab(tab);
                return;
            }
            splitOn = true;
            split.getItems().setAll(panes[0], panes[1]);
            split.setDividerPositions(0.5);
            show(1 - side, other);
            show(side, tab);
            other.onShown();
            focused = side;
            markFocus();
            if (active.get() == tab) activated(tab, false);
            else active.set(tab);
            return;
        }
        int from = paneOf(tab);
        if (from == side) {
            focusPane(side);
        } else if (from >= 0) {
            toOtherSide(tab);
        } else {
            if (shown[side] != null) shown[side].onHidden();
            show(side, tab);
            focused = side;
            markFocus();
            if (active.get() == tab) activated(tab, true);
            else active.set(tab);
        }
    }

    private void cycle(int by) {
        if (tabs.isEmpty()) return;
        if (visible.isEmpty()) return;
        int i = Math.max(0, visible.indexOf(active.get()));
        GimbalTab beside = splitOn ? shown[1 - focused] : null;
        for (int step = 1; step <= visible.size(); step++) {
            GimbalTab t = visible.get(Math.floorMod(i + by * step, visible.size()));
            if (t != beside) {
                active.set(t);
                return;
            }
        }
    }

    @Override
    public void openTab(GimbalTab tab) {
        if (tabs.contains(tab)) {
            active.set(tab);
            return;
        }
        Optional<GimbalTab> same = tab.key() == null ? Optional.empty()
                : tabs.stream().filter(t -> tab.key().equals(t.key())).findFirst();
        if (same.isPresent()) {
            tab.dispose();
            active.set(same.get());
            return;
        }
        tabs.add(active.get() == null ? tabs.size() : tabs.indexOf(active.get()) + 1, tab);
        active.set(tab);
    }

    @Override
    public void bringToFront(GimbalTab tab) {
        if (getScene().getWindow() instanceof Stage stage) {
            stage.setIconified(false);
            stage.toFront();
            stage.requestFocus();
        }
        if (tab != null && tabs.contains(tab)) active.set(tab);
    }

    /** Zeigt den Tab, ohne der Arbeit den Fokus zu nehmen: bei geteilter Ansicht in der anderen Haelfte. */
    private void reveal(GimbalTab tab) {
        if (!splitOn) {
            openTab(tab);
            return;
        }
        if (paneOf(tab) >= 0) return;
        if (!tabs.contains(tab)) tabs.add(tab);
        int other = 1 - focused;
        if (shown[other] != null) shown[other].onHidden();
        show(other, tab);
        tab.onShown();
        if (active.get() != null) active.get().onShown(); // Fokus zurueck
    }

    @Override
    public void closeTab(GimbalTab tab) {
        if (!tabs.contains(tab) || !tab.confirmClose()) return;
        int i = tabs.indexOf(tab);
        if (i < 0) return; // hat sich waehrend der Rueckfrage selbst beendet
        recent.remove(tab);
        int pane = paneOf(tab);
        if (pane >= 0 && splitOn) {
            // Schliesst man den Tab einer Haelfte, endet die Teilung; die andere Haelfte bleibt.
            focused = 1 - pane;
            unsplit();
        } else if (pane >= 0) {
            active.set(neighbour(i, tab, null));
        }
        tabs.remove(tab);
        recorder.closed(tab);
        if (lastTerminal == tab) lastTerminal = null;
        tab.dispose();
        if (tabs.isEmpty()) openTab(new HomeTab(app));
    }

    /** Nachfolger fuer einen geschlossenen Tab: der rechte Nachbar, sonst der linke, aber keiner, der schon zu sehen ist. */
    private GimbalTab neighbour(int index, GimbalTab closing, GimbalTab shownBeside) {
        // Zuerst im eigenen Space, damit die Ansicht nicht in ein anderes Projekt springt
        int own = visible.indexOf(closing);
        for (List<GimbalTab> list : List.of(visible, tabs)) {
            int from = list == visible ? own : index;
            if (from < 0) continue;
            for (int d = 1; d < list.size(); d++) {
                for (int j : new int[]{from + d, from - d}) {
                    if (j < 0 || j >= list.size()) continue;
                    GimbalTab t = list.get(j);
                    if (t != closing && t != shownBeside) return t;
                }
            }
        }
        return null;
    }

    /** Fragt bei ungespeicherten Dateien und laufenden Befehlen nach. */
    public boolean confirmExit() {
        for (GimbalTab t : List.copyOf(tabs)) {
            if (t instanceof TerminalTab) continue;
            if (t.modifiedProperty().get()) active.set(t);
            if (!t.confirmClose()) return false;
        }
        long running = tabs.stream().filter(t -> t instanceof TerminalTab x && x.isRunningCommand()).count();
        String message = running == 1 ? "A command is still running in one terminal." : running + " terminals still have commands running.";
        return running == 0 || confirm("Quit Gimbal", message + " Quit anyway?", "Quit");
    }

    @Override
    public boolean saveAll() {
        for (GimbalTab t : List.copyOf(tabs)) {
            if (t instanceof EditorTab e && e.modifiedProperty().get() && !e.save()) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- Titelleiste

    /** Stellt die Tabs in die Titelleiste, wenn eingestellt und moeglich. Erst aufrufen, wenn das Fenster zu sehen ist. */
    public void titleBar(Stage stage) {
        if (windowButtons == null) {
            windowButtons = new WindowButtons(stage, () -> {
                if (frame != null) frame.close();
            });
            top.getChildren().add(windowButtons);
            app.settings.onChange(s -> applyTitleBar(stage));
        }
        applyTitleBar(stage);
    }

    private void applyTitleBar(Stage stage) {
        boolean want = app.prefs().window.tabsInTitleBar;
        if (want && frame == null) {
            frame = dev.gimbal.theme.NativeFrame.extend(stage, this::titleArea, windowButtons).orElse(null);
        } else if (!want && frame != null) {
            frame.restore();
            frame = null;
        }
        boolean on = frame != null;
        windowButtons.setVisible(on);
        windowButtons.setManaged(on);
        top.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("in-title-bar"), on);
    }

    /** Die Titelleiste in Gimbals Hand; null = die von Windows. */
    public Optional<dev.gimbal.theme.NativeFrame> frame() {
        return Optional.ofNullable(frame);
    }

    /** Freie Flaechen der oberen Leiste ziehen das Fenster, Tabs und Knoepfe bleiben bedienbar. Koordinaten in der Szene. */
    dev.gimbal.theme.NativeFrame.Part titleArea(double x, double y) {
        if (!top.isVisible() || !within(top, x, y)) return dev.gimbal.theme.NativeFrame.Part.CLIENT;
        if (within(windowButtons.maximize, x, y)) return dev.gimbal.theme.NativeFrame.Part.MAXIMIZE;
        return interactiveAt(top, x, y) ? dev.gimbal.theme.NativeFrame.Part.CLIENT : dev.gimbal.theme.NativeFrame.Part.CAPTION;
    }

    private static boolean within(Node n, double sceneX, double sceneY) {
        return n.getScene() != null && n.localToScene(n.getLayoutBounds()).contains(sceneX, sceneY);
    }

    private static boolean interactiveAt(javafx.scene.Parent p, double x, double y) {
        for (Node n : p.getChildrenUnmodifiable()) {
            if (!n.isVisible() || !within(n, x, y)) continue;
            if (n instanceof javafx.scene.control.ButtonBase || n instanceof javafx.scene.control.ComboBoxBase<?>
                    || n instanceof javafx.scene.control.TextInputControl || n.getStyleClass().contains("tab")) return true;
            if (n instanceof javafx.scene.Parent q && interactiveAt(q, x, y)) return true;
        }
        return false;
    }

    public void shutdown() {
        watchShown.stop();
        if (frame != null) frame.restore();
        frame = null;
        app.debug.stop();
        saveTabs.stop();
        if (rememberTabs) openTabs().save(app.dirs.tabsFile());
        rememberTabs = false;
        List.copyOf(tabs).forEach(GimbalTab::dispose);
        app.drafts.close();
    }

    // ---------------------------------------------------------------- Ordner

    /** Sichtbare Dateien neu lesen, wenn sie sich ausserhalb geaendert haben. Verdeckte tun das beim Zeigen. */
    public void refreshShown() {
        app.groups.reloadChanged();
        for (GimbalTab t : shown) if (t != null) t.reloadIfChanged();
    }

    /** Die Datei im Editor hat Konfliktmarken: die Ansicht zum Aufloesen oeffnen. */
    private void resolveConflicts() {
        if (!(active.get() instanceof EditorTab e)) {
            toast("Open a file with merge conflicts first, or click it in the Git panel.", Tone.INFO);
            return;
        }
        Path file = e.file();
        if (!dev.gimbal.git.Conflicts.hasConflicts(e.text().orElse(""))) {
            toast(Texts.name(file) + " has no merge conflicts.", Tone.INFO);
            return;
        }
        if (e.modifiedProperty().get() && !e.save()) return;
        Path root = dev.gimbal.git.GitService.findRoot(file.getParent()).orElse(file.getParent());
        openTab(new dev.gimbal.git.ConflictTab(app, root, file));
    }

    /** Gruppen geoeffnet oder geschlossen: Tabs, Kacheln und Explorer neu ordnen. */
    private void regroup() {
        for (GimbalTab t : tabs) spaces.assign(t);
        GimbalTab now = active.get();
        Path space = now == null ? null : spaces.of(now);
        if (space != null) activeSpace.set(space);
        refreshSpaces();
        Path dir = directory.get();
        if (dir != null) explore(dir);
    }

    /** Zeigt den Ordner im Explorer; gehoert er zu einer offenen Projektgruppe, deren Ordner nebeneinander. */
    private void explore(Path dir) {
        Optional<ProjectGroup> group = ProjectGroups.containing(dir);
        if (group.isPresent()) explorer.showGroup(group.get());
        else explorer.show(dir);
    }

    private void setDirectory(Path dir) {
        directory.set(dir);
        app.git.setDirectory(dir);
        // Beim Wechsel in eine Datei bleibt der Baum stehen, sonst verliert man beim Lesen die Uebersicht.
        if (active.get() instanceof TerminalTab && app.prefs().files.followTerminal) explore(dir);
    }

    private void showDirectory(Path dir) {
        setDirectory(dir);
        explore(dir);
    }

    @Override
    public void navigateTo(Path dir) {
        if (active.get() instanceof TerminalTab t) {
            if (t.changeDirectory(dir)) {
                // Den Rest erledigt die Meldung der Shell; ohne "folgen" muss der Baum hier selbst springen.
                if (!app.prefs().files.followTerminal) explore(dir);
                return;
            }
            toast("Something is running in the terminal, it stays in its folder.", Tone.INFO);
            explore(dir);
            return;
        }
        showDirectory(dir);
    }

    // ---------------------------------------------------------------- Dateien

    @Override
    public void openFile(Path file) {
        openFile(file, 0);
    }

    @Override
    public void openFile(Path file, int line) {
        open(file, tab -> {
            if (tab instanceof EditorTab e && line > 0) e.goToLine(line);
        });
    }

    @Override
    public void openFile(Path file, int line, int column, int length) {
        open(file, tab -> {
            if (tab instanceof EditorTab e) e.select(line, column, length);
        });
    }

    /**
     * Oeffnet die Datei im passenden Tab und gibt ihn weiter (null, wenn sie keinen bekommt). Ist sie schon offen,
     * wird die Platte gar nicht gefragt. Antwortet die Platte nicht gleich, etwa ein Netzlaufwerk, bleibt das Fenster
     * bedienbar und der Tab kommt, sobald die Antwort da ist.
     */
    private void open(Path file, java.util.function.Consumer<GimbalTab> then) {
        GimbalTab known = tabs.stream().filter(t -> FileTab.keyOf(file).equals(t.key())).findFirst().orElse(null);
        if (known != null) {
            app.recentFiles.visit(file);
            openTab(known);
            then.accept(known);
            return;
        }
        CompletableFuture<DiskCheck.Kind> check = DiskCheck.ask(file);
        DiskCheck.Kind kind = DiskCheck.quick(check, DiskCheck.WAIT_MS);
        if (kind != null) {
            then.accept(open(file, kind));
            return;
        }
        Activity.Task waiting = app.activity.start("Waiting for " + DiskCheck.drive(file) + " to open " + Texts.name(file) + " …");
        check.thenAccept(k -> Platform.runLater(() -> {
            if (k == DiskCheck.Kind.MISSING) waiting.failed("Couldn't open " + Texts.name(file) + ", " + DiskCheck.drive(file) + " is not reachable");
            else waiting.done();
            then.accept(open(file, k));
        }));
    }

    private GimbalTab open(Path file, DiskCheck.Kind kind) {
        if (kind == DiskCheck.Kind.DIRECTORY) {
            navigateTo(file);
            return null;
        }
        if (kind != DiskCheck.Kind.FILE) {
            toast("File not found: " + file, Tone.WARNING);
            return null;
        }
        // Die Datei einer Projektgruppe oeffnet die Gruppe; ihren Text zeigt "Project group: edit file"
        if (ProjectGroup.isGroupFile(file)) {
            groupCommands.open(file);
            return null;
        }
        if (FileTypes.isProgram(file)) {
            toast("Gimbal doesn't start programs on click. Use the context menu to insert the path into the terminal.", Tone.INFO);
            return null;
        }
        if (FileTypes.isForeign(file)) {
            openExternally(file);
            return null;
        }
        GimbalTab tab = tabs.stream().filter(t -> FileTab.keyOf(file).equals(t.key())).findFirst().orElse(null);
        if (tab == null) {
            tab = createFileTab(file);
        }
        if (tab == null) return null;
        app.recentFiles.visit(file);
        openTab(tab);
        return tab;
    }

    /** Der zuletzt angemeldete passende Oeffner gewinnt, so koennen Erweiterungen eingebaute ersetzen. */
    private GimbalTab createFileTab(Path file) {
        FileOpener opener = app.fileOpeners.stream().filter(o -> o.accepts().test(file)).reduce((a, b) -> b).orElseThrow();
        return opener.open().apply(app, file);
    }

    private Optional<EditorTab> editorOf(Path file) {
        String key = FileTab.keyOf(file);
        return tabs.stream().filter(t -> t instanceof EditorTab && key.equals(t.key())).map(EditorTab.class::cast).findFirst();
    }

    @Override
    public Optional<String> editorText(Path file) {
        return editorOf(file).flatMap(EditorTab::text);
    }

    @Override
    public boolean renameClass(Path file, String name, Runnable done) {
        String old = Texts.name(file).replaceFirst("\\.java$", "");
        return editorOf(file).map(e -> e.renameType(old, name, done)).orElse(false);
    }

    @Override
    public void editInEditor(Path file, List<TextChange> changes) {
        editorOf(file).ifPresent(e -> e.change(changes));
    }

    private void openExternally(Path file) {
        Async.run(() -> {
            java.awt.Desktop.getDesktop().open(file.toFile());
            return null;
        }, x -> { }, t -> toast("No program is set up for this file: " + file.getFileName(), Tone.WARNING));
    }

    // ---------------------------------------------------------------- Terminals

    @Override
    public TerminalTab openTerminal(ShellProfile profile, Path dir) {
        TerminalTab tab = createTerminal(profile, dir);
        openTab(tab);
        return tab;
    }

    private TerminalTab createTerminal(ShellProfile profile, Path dir) {
        ShellProfile p = profile != null ? profile : app.shells.resolve(app.prefs().terminal.defaultShell);
        TerminalTab tab = new TerminalTab(app, p, dir != null ? dir : directory.get());
        tab.setOnDirectory(d -> {
            app.history.visit(d);
            if (active.get() == tab) setDirectory(d);
            // Wechselt ein Terminal per cd in ein anderes Projekt, zieht es in dessen Space um, und die Ansicht mit
            if (spaces.assign(tab)) {
                if (active.get() == tab) activeSpace.set(spaces.of(tab));
                refreshSpaces();
            }
        });
        tab.setOnRun((command, success) -> {
            Path space = spaces.of(tab);
            if (space == null) return;
            if (success) failedRuns.remove(space);
            else failedRuns.put(space, new FailedRun(command, tab));
            refreshRail();
        });
        tab.setOnPrompt(() -> {
            if (active.get() != tab) return;
            app.git.refresh();
            explorer.refresh();
            refreshShown();
        });
        return tab;
    }

    @Override
    public Optional<TerminalTab> currentTerminal() {
        if (active.get() instanceof TerminalTab t) return Optional.of(t);
        if (lastTerminal != null) return Optional.of(lastTerminal);
        return tabs.stream().filter(TerminalTab.class::isInstance).map(TerminalTab.class::cast).findFirst();
    }

    @Override
    public TerminalTab runInTerminal(Path dir, Function<ShellProfile, String> command) {
        for (GimbalTab t : tabs) {
            if (t instanceof TerminalTab x && x.isIdle() && x.directory().filter(dir::equals).isPresent()) {
                reveal(x);
                x.run(command);
                return x;
            }
        }
        TerminalTab tab = createTerminal(null, dir);
        tab.runWhenReady(command);
        reveal(tab);
        return tab;
    }

    @Override
    public void runTask(dev.gimbal.run.ProjectTask task) {
        runner.start(task);
    }

    // ---------------------------------------------------------------- Sonstiges

    @Override
    public void toast(String message, Tone tone) { toasts.show(message, tone); }

    @Override
    public javafx.scene.Scene scene() { return getScene(); }

    @Override
    public boolean confirm(String title, String message, String yes) {
        return Dialogs.confirm(getScene(), title, message, yes);
    }

    @Override
    public Optional<String> prompt(String title, String message, String initial) {
        return Dialogs.prompt(getScene(), title, message, initial);
    }

    @Override
    public void openAsText(Path file) {
        openTab(new EditorTab(app, file));
    }

    @Override
    public Optional<String> promptSecret(String title, String message) {
        return Dialogs.promptSecret(getScene(), title, message);
    }

    @Override
    public void choose(String title, List<PaletteItem> items) {
        openPalette(title, q -> Fuzzy.filter(q, items, i -> i.title() + " " + i.subtitle(), 200));
    }

    @Override
    public void openUrl(String url) {
        try {
            Native.outside(url, () -> host.showDocument(url));
        } catch (Exception e) {
            toast("Couldn't open " + url + ": " + Texts.message(e), Tone.ERROR);
        }
    }

    @Override
    public List<GimbalTab> tabs() { return List.copyOf(tabs); }

    @Override
    public ReadOnlyObjectProperty<GimbalTab> activeTabProperty() { return active; }

    @Override
    public ReadOnlyObjectProperty<Path> directoryProperty() { return directory.getReadOnlyProperty(); }

    /** Fuer Tests: der Tab, der gerade in der anderen Haelfte steht. */
    public Optional<GimbalTab> besideTab() {
        return splitOn ? Optional.ofNullable(shown[1 - focused]) : Optional.empty();
    }

    /** Fuer Tests: die Projektsuche. */
    public SearchPanel searchPanel() {
        return search;
    }

    /** Fuer Tests: Starten, Bauen, Testen. */
    public Runner runner() {
        return runner;
    }
}
