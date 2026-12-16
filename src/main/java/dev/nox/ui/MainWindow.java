package dev.nox.ui;

import dev.nox.core.AppCommand;
import dev.nox.core.Async;
import dev.nox.core.CommandRegistry;
import dev.nox.core.Fuzzy;
import dev.nox.core.Settings;
import dev.nox.core.Texts;
import dev.nox.editor.EditorTab;
import dev.nox.editor.ProblemsPanel;
import dev.nox.editor.WorkspaceEdits;
import dev.nox.ext.AppContext;
import dev.nox.ext.FileOpener;
import dev.nox.ext.Workspace;
import dev.nox.files.FileExplorer;
import dev.nox.files.FileTypes;
import dev.nox.git.GitPanel;
import dev.nox.home.HomeTab;
import dev.nox.settings.SettingsTab;
import dev.nox.terminal.RunResult;
import dev.nox.terminal.ShellProfile;
import dev.nox.terminal.TerminalTab;
import javafx.application.HostServices;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/** Das Hauptfenster: Seitenleisten, Tabs, Git-Leiste, Palette und Hinweise. */
public final class MainWindow extends StackPane implements Workspace {
    /** So viel Breite soll dem Inhalt neben den Seitenleisten mindestens bleiben. */
    private static final double MIN_CONTENT = 420;

    private final AppContext app;
    private final HostServices host;
    private final ObservableList<NoxTab> tabs = FXCollections.observableArrayList();
    private final SimpleObjectProperty<NoxTab> active = new SimpleObjectProperty<>();
    private final ReadOnlyObjectWrapper<Path> directory = new ReadOnlyObjectWrapper<>();

    private final StackPane stage = new StackPane();
    private final VBox center = new VBox();
    private final ToastLayer toasts = new ToastLayer();
    private final CommandPalette palette = new CommandPalette();
    private final FileExplorer explorer;
    private final GitPanel gitPanel;
    private final SlidePanel explorerHolder;
    private final SlidePanel gitHolder;
    private final ProblemsPanel problems;
    private final SlidePanel problemsHolder;
    private final HBox middle;
    private final Button explorerButton;
    private final Button gitButton;
    /** Zuletzt geoeffnete Seitenleiste; die andere weicht zuerst, wenn es eng wird. */
    private boolean gitOpenedLast;
    private final QuickOpen quickOpen;
    private TerminalTab lastTerminal;

    public MainWindow(AppContext app, HostServices host) {
        this.app = app;
        this.host = host;
        app.attach(this);

        explorer = new FileExplorer(app);
        gitPanel = new GitPanel(app);
        quickOpen = new QuickOpen(app, gitPanel);
        Settings.Files f = app.prefs().files;
        explorerHolder = new SlidePanel(explorer, SlidePanel.Edge.LEFT, 180, f.explorerWidth,
                w -> app.settings.updateQuietly(s -> s.files.explorerWidth = w));
        gitHolder = new SlidePanel(gitPanel, SlidePanel.Edge.RIGHT, 230, f.gitPanelWidth,
                w -> app.settings.updateQuietly(s -> s.files.gitPanelWidth = w));
        problems = new ProblemsPanel(app, () -> app.commands.run("problems.toggle"));
        problemsHolder = new SlidePanel(problems,
                SlidePanel.Edge.BOTTOM, 90, f.problemsHeight, h -> app.settings.updateQuietly(s -> s.files.problemsHeight = h));
        explorerButton = Ui.iconButton("fth-folder", "Explorer", () -> app.commands.run("explorer.toggle"));
        gitButton = Ui.iconButton("fth-git-branch", "Git", () -> app.commands.run("git.panel"));

        TabStrip strip = new TabStrip(tabs, active, this::closeTab,
                Ui.iconButton("fth-plus", "Neues Terminal", () -> openTerminal(null, null)), shellMenuButton());
        stage.setMinSize(0, 0);
        VBox.setVgrow(stage, Priority.ALWAYS);
        center.getChildren().addAll(stage, problemsHolder);

        middle = new HBox(explorerHolder, center, gitHolder);
        HBox.setHgrow(center, Priority.ALWAYS);
        center.setMinWidth(0);
        middle.widthProperty().addListener((o, a, b) -> arrangePanels(false));
        center.heightProperty().addListener((o, a, b) -> problemsHolder.setLimit(Math.max(90, b.doubleValue() * 0.6)));
        BorderPane root = new BorderPane(middle);
        root.setTop(strip);
        root.setLeft(rail());
        StackPane.setAlignment(toasts, Pos.BOTTOM_RIGHT);
        getChildren().addAll(root, toasts, palette);

        active.addListener((o, before, now) -> switchTab(before, now));
        app.settings.onChange(s -> {
            arrangePanels(true);
        });
        app.lsp.setEditor(edit -> new WorkspaceEdits(app).apply(edit).ok());
        watchIncomingCommits();
        app.lastRun.addListener((o, before, run) -> showRun(run));
        registerCommands();
        addEventFilter(KeyEvent.KEY_PRESSED, this::onShortcut);
    }

    /**
     * Haelt den Inhalt benutzbar: Wird das Fenster schmal, werden die Seitenleisten erst schmaler und
     * verschwinden dann, die zuletzt geoeffnete zuletzt. Wird es wieder breit, kommen sie zurueck.
     */
    private void arrangePanels(boolean animate) {
        Settings.Files f = app.prefs().files;
        double width = middle.getWidth();
        boolean left = f.explorerVisible;
        boolean right = f.gitPanelVisible;
        if (width > 0) {
            double room = width - MIN_CONTENT;
            if (left && right && room < explorerHolder.min() + gitHolder.min()) {
                if (gitOpenedLast) left = false;
                else right = false;
            }
            if (left && room < explorerHolder.min()) left = false;
            if (right && room < gitHolder.min()) right = false;
            double both = left && right ? room / 2 : room;
            explorerHolder.setLimit(Math.max(explorerHolder.min(), right ? Math.max(both, room - gitHolder.size()) : room));
            gitHolder.setLimit(Math.max(gitHolder.min(), left ? Math.max(gitHolder.min(), room - explorerHolder.size()) : room));
        }
        explorerHolder.setOpen(left, animate);
        gitHolder.setOpen(right, animate);
        mark(explorerButton, left);
        mark(gitButton, right);
    }

    private static void mark(Button b, boolean on) {
        b.getStyleClass().remove("on");
        if (on) b.getStyleClass().add("on");
    }

    private void toggleExplorer() {
        gitOpenedLast = false;
        app.settings.update(s -> s.files.explorerVisible = !explorerHolder.isOpen());
    }

    private void toggleGit() {
        gitOpenedLast = true;
        app.settings.update(s -> s.files.gitPanelVisible = !gitHolder.isOpen());
    }

    /** Der Prompt zeigt den Stand vom letzten Befehl. Neue Commits vom Server sollen trotzdem auffallen. */
    private void watchIncomingCommits() {
        app.git.statusProperty().addListener((o, before, now) -> {
            if (before == null || now == null || !before.root().equals(now.root()) || !before.upstream().equals(now.upstream())) return;
            int fresh = now.incomingCommits() - before.incomingCommits();
            if (fresh > 0) toast(fresh + (fresh == 1 ? " neuer Commit" : " neue Commits") + " auf " + now.upstream(), Tone.INFO);
        });
    }

    private void showRun(RunResult run) {
        if (run.locations().isEmpty()) return;
        problems.showLastRun();
        if (run.fromEditor()) problemsHolder.setOpen(true, true);
        else if (!problemsHolder.isOpen()) {
            toast(Texts.count(run.locations().size(), "Fehlerstelle", "Fehlerstellen") + " in der Ausgabe gefunden. Anzeigen mit Strg+Umschalt+M.", Tone.INFO);
        }
    }

    private void code(String command) {
        if (active.get() instanceof EditorTab e) e.command(command);
        else toast("Dafür muss eine Datei im Editor offen sein.", Tone.INFO);
    }

    private Node rail() {
        Region gap = new Region();
        VBox.setVgrow(gap, Priority.ALWAYS);
        VBox rail = new VBox(4,
                Ui.iconButton("fth-home", "Startseite", () -> app.commands.run("home.open")),
                explorerButton,
                gitButton,
                Ui.iconButton("fth-search", "Datei suchen", () -> app.commands.run("file.find")),
                gap,
                Ui.iconButton("fth-command", "Befehle", () -> app.commands.run("palette.commands")),
                Ui.iconButton("fth-settings", "Einstellungen", () -> app.commands.run("settings.open")));
        rail.setAlignment(Pos.TOP_CENTER);
        rail.getStyleClass().add("rail");
        return rail;
    }

    private Button shellMenuButton() {
        Button b = Ui.iconButton("fth-chevron-down", "Andere Shell", () -> {});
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

    private void registerCommands() {
        add("tab.new", "Neues Terminal", "fth-plus", "Ctrl+Shift+T", () -> openTerminal(null, null));
        add("tab.close", "Tab schließen", "fth-x", "Ctrl+Shift+W", () -> closeTab(active.get()));
        add("tab.next", "Nächster Tab", "fth-arrow-right", "Ctrl+Tab", () -> cycle(1));
        add("tab.previous", "Vorheriger Tab", "fth-arrow-left", "Ctrl+Shift+Tab", () -> cycle(-1));
        add("palette.commands", "Befehlspalette", "fth-command", "Ctrl+Shift+P",
                () -> openPalette("Befehl suchen", quickOpen.commands()));
        add("palette.folders", "Zu Ordner springen", "fth-corner-down-right", "Ctrl+Shift+O",
                () -> openPalette("Ordner suchen oder Pfad eintippen", quickOpen.folders(directory.get())));
        add("file.find", "Datei suchen", "fth-search", "Ctrl+P", () -> {
            Path base = quickOpen.fileRoot(directory.get());
            if (base != null) openPalette("Datei in " + base + " suchen", quickOpen.files(base));
        });
        add("file.run", "Aktuelle Datei ausführen", "fth-play", "F5", () -> {
            if (active.get() instanceof EditorTab e) e.run();
        });
        add("home.open", "Startseite", "fth-home", "Ctrl+Shift+H", () -> openTab(new HomeTab(app)));
        add("settings.open", "Einstellungen", "fth-settings", "Ctrl+Comma", () -> openTab(new SettingsTab(app)));
        add("explorer.toggle", "Explorer ein/aus", "fth-sidebar", "Ctrl+Shift+E",
                this::toggleExplorer);
        add("git.panel", "Git-Panel ein/aus", "fth-git-branch", "Ctrl+Shift+G",
                this::toggleGit);
        add("git.branch", "Git: Branch wechseln", "fth-git-merge", "Ctrl+Shift+B", () -> {
            if (app.git.status() == null) toast("Hier ist kein Git-Repository.", Tone.INFO);
            else openPalette("Branch wählen", quickOpen.branches(app.git.status()));
        });
        add("git.fetch", "Git: Abrufen (Fetch)", "fth-refresh-cw", "", gitPanel::fetch);
        add("git.pull", "Git: Holen (Pull)", "fth-download", "", gitPanel::pull);
        add("git.push", "Git: Hochladen (Push)", "fth-upload", "", gitPanel::push);
        add("problems.toggle", "Probleme ein/aus", "fth-alert-triangle", "Ctrl+Shift+M",
                () -> problemsHolder.setOpen(!problemsHolder.isOpen(), true));
        add("code.actions", "Code: Korrekturen und Umbauten (Alt+Enter)", "fth-tool", "", () -> code("actions"));
        add("code.rename", "Code: Umbenennen (F2)", "fth-edit-2", "", () -> code("rename"));
        add("code.definition", "Code: Zur Definition (F12)", "fth-corner-down-right", "", () -> code("definition"));
        add("code.references", "Code: Verwendungen suchen (Umschalt+F12)", "fth-list", "", () -> code("references"));
        add("code.symbols", "Code: Zu Symbol springen", "fth-hash", "Ctrl+Shift+S", () -> code("symbols"));
        add("code.format", "Code: Formatieren (Umschalt+Alt+F)", "fth-align-left", "", () -> code("format"));
        add("code.imports", "Code: Imports ordnen (Umschalt+Alt+O)", "fth-package", "", () -> code("imports"));
        add("code.next", "Code: Nächstes Problem (F8)", "fth-chevrons-down", "", () -> code("next"));
        add("code.restart", "Code: Sprachserver neu starten", "fth-refresh-cw", "", () -> app.lsp.restart());
        add("font.bigger", "Schrift größer", "fth-zoom-in", "Ctrl+Plus", () -> zoom(1));
        add("font.smaller", "Schrift kleiner", "fth-zoom-out", "Ctrl+Minus", () -> zoom(-1));
        add("font.reset", "Schriftgröße zurücksetzen", "fth-type", "Ctrl+0", () -> zoom(0));
    }

    private void add(String id, String title, String icon, String shortcut, Runnable action) {
        app.commands.register(new AppCommand(id, title, icon, shortcut, action));
    }

    private void onShortcut(KeyEvent e) {
        if (palette.isVisible()) return;
        Node focus = getScene().getFocusOwner();
        // In den Einstellungen wird gerade ein neues Kuerzel aufgenommen
        if (focus != null && focus.getProperties().get("nox.capturing") instanceof boolean[] c && c[0]) return;
        app.commands.match(e).ifPresent(c -> {
            e.consume();
            c.action().run();
        });
    }

    private void openPalette(String placeholder, Function<String, List<PaletteItem>> provider) {
        palette.open(placeholder, provider, () -> {
            if (active.get() != null) active.get().onShown();
        });
    }

    private void zoom(int by) {
        boolean editor = active.get() instanceof EditorTab;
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
            toast("Der Startordner in den Einstellungen ist ungültig.", Tone.WARNING);
        }
        showDirectory(dir);
        if (app.prefs().window.openHomeOnStart) openTab(new HomeTab(app));
        else openTerminal(null, dir);
    }

    private void switchTab(NoxTab before, NoxTab now) {
        if (before != null) before.onHidden();
        if (now == null) {
            stage.getChildren().clear();
            return;
        }
        Node content = now.content();
        stage.getChildren().setAll(content);
        if (now instanceof TerminalTab t) lastTerminal = t;
        else Ui.reveal(content, 8, 0);
        now.directory().ifPresent(this::setDirectory);
        now.onShown();
    }

    private void cycle(int by) {
        if (!tabs.isEmpty()) active.set(tabs.get(Math.floorMod(tabs.indexOf(active.get()) + by, tabs.size())));
    }

    @Override
    public void openTab(NoxTab tab) {
        if (tabs.contains(tab)) {
            active.set(tab);
            return;
        }
        Optional<NoxTab> same = tab.key() == null ? Optional.empty()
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
    public void closeTab(NoxTab tab) {
        if (!tabs.contains(tab) || !tab.confirmClose()) return;
        int i = tabs.indexOf(tab);
        if (i < 0) return; // hat sich waehrend der Rueckfrage selbst beendet
        if (active.get() == tab) active.set(tabs.size() == 1 ? null : tabs.get(i == tabs.size() - 1 ? i - 1 : i + 1));
        tabs.remove(tab);
        if (lastTerminal == tab) lastTerminal = null;
        tab.dispose();
        if (tabs.isEmpty()) openTab(new HomeTab(app));
    }

    /** Fragt bei ungespeicherten Dateien und laufenden Befehlen nach. */
    public boolean confirmExit() {
        for (NoxTab t : List.copyOf(tabs)) {
            if (t instanceof TerminalTab) continue;
            if (t.modifiedProperty().get()) active.set(t);
            if (!t.confirmClose()) return false;
        }
        long running = tabs.stream().filter(t -> t instanceof TerminalTab x && x.isRunningCommand()).count();
        String message = running == 1 ? "In einem Terminal läuft noch ein Befehl." : "In " + running + " Terminals laufen noch Befehle.";
        return running == 0 || confirm("Nox beenden", message + " Trotzdem beenden?", "Beenden");
    }

    public void shutdown() {
        List.copyOf(tabs).forEach(NoxTab::dispose);
    }

    // ---------------------------------------------------------------- Ordner

    private void setDirectory(Path dir) {
        directory.set(dir);
        app.git.setDirectory(dir);
        // Beim Wechsel in eine Datei bleibt der Baum stehen, sonst verliert man beim Lesen die Uebersicht.
        if (active.get() instanceof TerminalTab && app.prefs().files.followTerminal) explorer.show(dir);
    }

    private void showDirectory(Path dir) {
        setDirectory(dir);
        explorer.show(dir);
    }

    @Override
    public void navigateTo(Path dir) {
        if (active.get() instanceof TerminalTab t) {
            if (t.changeDirectory(dir)) {
                // Den Rest erledigt die Meldung der Shell; ohne "folgen" muss der Baum hier selbst springen.
                if (!app.prefs().files.followTerminal) explorer.show(dir);
                return;
            }
            toast("Im Terminal läuft gerade etwas, es bleibt in seinem Ordner.", Tone.INFO);
            explorer.show(dir);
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
        if (Files.isDirectory(file)) {
            navigateTo(file);
            return;
        }
        if (!Files.isRegularFile(file)) {
            toast("Datei nicht gefunden: " + file, Tone.WARNING);
            return;
        }
        if (FileTypes.isProgram(file)) {
            toast("Programme startet Nox nicht per Klick. Über das Kontextmenü kannst du den Pfad ins Terminal einfügen.", Tone.INFO);
            return;
        }
        if (FileTypes.isForeign(file)) {
            openExternally(file);
            return;
        }
        NoxTab tab = tabs.stream().filter(t -> ("file:" + file).equals(t.key())).findFirst().orElse(null);
        if (tab == null) {
            // Der zuletzt angemeldete passende Oeffner gewinnt, so koennen Erweiterungen eingebaute ersetzen.
            FileOpener opener = app.fileOpeners.stream().filter(o -> o.accepts().test(file))
                    .reduce((a, b) -> b).orElseThrow();
            tab = opener.open().apply(app, file);
        }
        if (tab == null) return;
        app.recentFiles.visit(file);
        openTab(tab);
        if (line > 0 && tab instanceof EditorTab e) e.goToLine(line);
    }

    private void openExternally(Path file) {
        Async.run(() -> {
            java.awt.Desktop.getDesktop().open(file.toFile());
            return null;
        }, x -> { }, t -> toast("Für diese Datei gibt es kein passendes Programm: " + file.getFileName(), Tone.WARNING));
    }

    // ---------------------------------------------------------------- Terminals

    @Override
    public TerminalTab openTerminal(ShellProfile profile, Path dir) {
        ShellProfile p = profile != null ? profile : app.shells.resolve(app.prefs().terminal.defaultShell);
        TerminalTab tab = new TerminalTab(app, p, dir != null ? dir : directory.get());
        tab.setOnDirectory(d -> {
            app.history.visit(d);
            if (active.get() == tab) setDirectory(d);
        });
        tab.setOnPrompt(() -> {
            if (active.get() != tab) return;
            app.git.refresh();
            explorer.refresh();
        });
        openTab(tab);
        return tab;
    }

    @Override
    public Optional<TerminalTab> currentTerminal() {
        if (active.get() instanceof TerminalTab t) return Optional.of(t);
        if (lastTerminal != null) return Optional.of(lastTerminal);
        return tabs.stream().filter(TerminalTab.class::isInstance).map(TerminalTab.class::cast).findFirst();
    }

    @Override
    public void runInTerminal(Path dir, Function<ShellProfile, String> command) {
        for (NoxTab t : tabs) {
            if (t instanceof TerminalTab x && x.isIdle() && x.directory().filter(dir::equals).isPresent()) {
                active.set(x);
                x.run(command);
                return;
            }
        }
        openTerminal(null, dir).runWhenReady(command);
    }

    // ---------------------------------------------------------------- Sonstiges

    @Override
    public void toast(String message, Tone tone) { toasts.show(message, tone); }

    @Override
    public boolean confirm(String title, String message, String yes) {
        return Dialogs.confirm(getScene(), title, message, yes);
    }

    @Override
    public Optional<String> prompt(String title, String message, String initial) {
        return Dialogs.prompt(getScene(), title, message, initial);
    }

    @Override
    public void choose(String title, List<PaletteItem> items) {
        openPalette(title, q -> Fuzzy.filter(q, items, i -> i.title() + " " + i.subtitle(), 200));
    }

    @Override
    public void openUrl(String url) { host.showDocument(url); }

    @Override
    public List<NoxTab> tabs() { return List.copyOf(tabs); }

    @Override
    public ReadOnlyObjectProperty<NoxTab> activeTabProperty() { return active; }

    @Override
    public ReadOnlyObjectProperty<Path> directoryProperty() { return directory.getReadOnlyProperty(); }
}
