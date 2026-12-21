package dev.gimbal.terminal;

import dev.gimbal.core.Texts;
import dev.gimbal.core.Async;
import dev.gimbal.core.Settings;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.WorkEvents;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.terminal.CommandBlocks.Block;
import dev.gimbal.ui.GimbalTab;
import dev.gimbal.ui.Ui;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Ein Terminal-Tab: Ansicht, Suche, Kontextmenue und die Verbindung zur Arbeitsflaeche. */
public final class TerminalTab extends GimbalTab {
    private static final Pattern FILE_POSITION = Pattern.compile("(.+?)(?::(\\d+))?(?::\\d+)?:?");

    /** So lange darf WSL brauchen, bis es beim ersten Mal hochgefahren ist. */
    private static final int WSL_SECONDS = 20;

    private final AppContext app;
    private final ShellProfile profile;
    private final Path startDirectory;
    private final TerminalView view;
    private final StackPane root;
    private final HBox searchBar;
    private final TextField searchField = new TextField();
    private final Label searchInfo = Ui.label("", "muted", "small");
    private final Runnable unsubscribe;
    private final ChangeListener<Object> themeListener;
    private Function<ShellProfile, String> firstCommand;
    private Consumer<Path> onDirectory = p -> {};
    private Runnable onPrompt = () -> {};
    private BiConsumer<String, Boolean> onRun = (command, success) -> {};
    private long commandMark;
    private String lastCommand = "";
    private boolean fromEditor;
    private boolean started;
    private boolean disposed;
    /** Was gerade laeuft; OTHER = nichts Besonderes. */
    private WorkEvents.Task runningTask = WorkEvents.Task.OTHER;
    private boolean visible;

    public TerminalTab(AppContext app, ShellProfile profile, Path directory) {
        super(profile.name(), profile.icon());
        this.app = app;
        this.profile = profile;
        this.startDirectory = directory;
        // Schon vor dem Start der Shell, denn wiederhergestellte Terminals starten sie erst beim Ansehen
        if (profile.integrated() && directory != null) titleProperty().set(Texts.name(directory));
        view = new TerminalView(app.prefs(), app.themes.current());
        searchBar = buildSearch();
        root = new StackPane(view, searchBar);
        StackPane.setAlignment(searchBar, Pos.TOP_RIGHT);

        unsubscribe = app.settings.onChange((Settings s) -> view.apply(s, app.themes.current()));
        themeListener = (o, a, b) -> view.apply(app.prefs(), app.themes.current());
        app.themes.currentProperty().addListener(themeListener);

        view.setOnLink(this::openLink);
        view.setOnMenu(this::showMenu);
        view.setBlockActions(new BlockActions());
        view.setConfirmPaste(text -> app.workspace().confirm("Paste multiple lines",
                "The text has multiple lines. Each line may run as a command right away.\n\n" + Texts.shorten(text.strip(), 400),
                "Paste anyway"));
        view.setOnDragOver(e -> {
            if (e.getDragboard().hasFiles()) e.acceptTransferModes(TransferMode.COPY);
            e.consume();
        });
        view.setOnDragDropped(e -> {
            insert(e.getDragboard().getFiles().stream().map(File::getPath).map(this::quoteIfNeeded)
                    .collect(Collectors.joining(" ")));
            e.setDropCompleted(true);
            e.consume();
        });
        view.titleProperty().addListener((o, a, t) -> {
            if (!profile.integrated() && !t.isBlank()) titleProperty().set(t);
        });
    }

    @Override
    public void onShown() {
        visible = true;
        if (started) {
            view.requestFocus();
            view.requestPaint();
            return;
        }
        started = true;
        // Erst starten, wenn die Groesse feststeht: So bekommt die Shell gleich die richtige Spaltenzahl.
        if (view.getWidth() > 0) {
            Platform.runLater(this::startShell);
        } else {
            view.widthProperty().addListener(new ChangeListener<Number>() {
                @Override
                public void changed(javafx.beans.value.ObservableValue<? extends Number> o, Number a, Number w) {
                    if (w.doubleValue() <= 0) return;
                    view.widthProperty().removeListener(this);
                    Platform.runLater(TerminalTab.this::startShell);
                }
            });
        }
    }

    @Override
    public void onHidden() {
        visible = false;
    }

    private void startShell() {
        if (disposed) return; // gleich wieder geschlossen: sonst liefe eine Shell ohne Tab weiter
        try {
            // Nachzusehen, ob es einen Ordner in Linux gibt, startete hier erst einmal WSL und hielte das Fenster an
            Path dir = profile.startsInsideLinux(startDirectory) || Files.isDirectory(startDirectory) ? startDirectory : Path.of(System.getProperty("user.home"));
            TerminalSession session = view.open(profile, app.prompt.environment(), dir);
            session.cwdProperty().addListener((o, a, p) -> directoryChanged(p));
            session.runningProperty().addListener((o, a, r) -> busyProperty().set(r));
            session.setOnCommandStarted(() -> {
                commandMark = view.mark();
                lastCommand = view.commandStarted();
                WorkEvents.Task task = CommandInsight.taskOf(lastCommand);
                runningTask = task;
                app.work.tell(l -> l.started(task));
            });
            session.setOnCommandFinished(this::commandFinished);
            session.setOnPrompt(() -> {
                runFirstCommand();
                onPrompt.run();
            });
            directoryChanged(dir);
            session.start(this::exited);
            if (!profile.integrated() && firstCommand != null) {
                session.send(firstCommand.apply(profile) + "\r");
                firstCommand = null;
            }
            if (profile.kind() == ShellProfile.Kind.WSL) sendAnywayAfter(WSL_SECONDS);
            view.requestFocus();
        } catch (IOException | RuntimeException e) {
            app.workspace().toast(profile.name() + " could not be started: " + e.getMessage(), Tone.ERROR);
            app.workspace().closeTab(this);
        }
    }

    /** In WSL kann eine Shell laufen, die sich nicht meldet, etwa dash. Ein gestarteter Befehl soll trotzdem ankommen. */
    private void sendAnywayAfter(int seconds) {
        PauseTransition wait = new PauseTransition(Duration.seconds(seconds));
        wait.setOnFinished(e -> {
            if (disposed || firstCommand == null || view.session() == null) return;
            view.session().send(firstCommand.apply(profile) + "\r");
            firstCommand = null;
        });
        wait.play();
    }

    private void directoryChanged(Path dir) {
        if (profile.integrated()) {
            titleProperty().set(Texts.name(dir));
        }
        tooltipProperty().set(profile.name() + "\n" + dir);
        onDirectory.accept(dir);
    }

    private void commandFinished(TerminalSession.CommandResult r) {
        String command = view.commandFinished(r, profile.kind() != ShellProfile.Kind.CMD).map(Block::command).orElse("");
        tellRun(r, command);
        collectErrors(r, command);
        int limit = app.prefs().terminal.notifyAfterSeconds;
        boolean away = !visible || root.getScene() == null || !root.getScene().getWindow().isFocused();
        tellFinished(r, command, away && limit > 0 && r.duration().toSeconds() >= limit);
        if (limit <= 0 || !away || r.duration().toSeconds() < limit) return;
        String time = r.duration().toMinutes() > 0
                ? r.duration().toMinutes() + " min " + r.duration().toSecondsPart() + " s" : r.duration().toSeconds() + " s";
        app.workspace().toast(titleProperty().get() + ": command " + (r.exitCode() == 0 ? "finished" : "failed")
                + " after " + time, r.exitCode() == 0 ? Tone.SUCCESS : Tone.WARNING);
    }

    /** Nur Laeufe, also Build, Test und was aus der App gestartet wurde. Ein "grep" ohne Treffer ist kein Fehlschlag. */
    private void tellRun(TerminalSession.CommandResult r, String command) {
        if (!fromEditor && CommandInsight.taskOf(command) == WorkEvents.Task.OTHER) return;
        CommandBlocks.State state = CommandBlocks.stateOf(r.exitCode(), profile.kind() != ShellProfile.Kind.CMD);
        if (state == CommandBlocks.State.OK || state == CommandBlocks.State.FAILED) onRun.accept(oneLine(command), state == CommandBlocks.State.OK);
    }

    private void tellFinished(TerminalSession.CommandResult r, String command, boolean away) {
        // Was als Build gemeldet wurde, endet auch als Build, selbst wenn die Zeile jetzt anders gelesen wird
        WorkEvents.Task task = runningTask == WorkEvents.Task.OTHER ? CommandInsight.taskOf(command) : runningTask;
        runningTask = WorkEvents.Task.OTHER;
        Optional<CommandInsight.Tests> tests = task == WorkEvents.Task.TEST
                ? CommandInsight.tests(view.linesSince(commandMark, 20_000)) : Optional.empty();
        CommandBlocks.State state = CommandBlocks.stateOf(r.exitCode(), profile.kind() != ShellProfile.Kind.CMD);
        boolean known = state == CommandBlocks.State.OK || state == CommandBlocks.State.FAILED;
        WorkEvents.Finished done = new WorkEvents.Finished(task, command, state == CommandBlocks.State.OK, known, r.duration().toMillis(),
                tests.map(CommandInsight.Tests::passed).orElse(-1), tests.map(CommandInsight.Tests::failed).orElse(-1), away,
                () -> app.workspace().bringToFront(this));
        app.work.tell(l -> l.finished(done));
        if (!done.success()) return;
        String git = CommandInsight.gitAction(command);
        if ("commit".equals(git)) app.work.tell(WorkEvents.Listener::committed);
        if ("push".equals(git)) app.work.tell(WorkEvents.Listener::pushed);
    }

    /** Fehlerstellen aus der Ausgabe fuer die Liste "Letzter Lauf". cmd kennt keinen Exit-Code, dort zaehlt nur der Fund. */
    private void collectErrors(TerminalSession.CommandResult r, String command) {
        boolean editor = fromEditor;
        fromEditor = false;
        boolean unknown = profile.kind() == ShellProfile.Kind.CMD;
        if (r.exitCode() == 0 && !unknown && !editor) return;
        List<String> output = view.linesSince(commandMark, 5000);
        Path dir = view.session().cwdProperty().get();
        Async.run(() -> r.exitCode() == 0 && !unknown ? List.<OutputLocations.Location>of() : OutputLocations.find(output, dir), found -> {
            if (found.isEmpty() && !editor) return;
            app.lastRun.set(new RunResult(Texts.shorten(oneLine(command), 120), r.exitCode(), r.duration(), editor, found));
        });
    }

    private static String oneLine(String command) {
        return command.replace('\n', ' ');
    }

    /** Wer die Shell selbst beendet, will den Tab los sein. Bricht sie ab, soll man die letzte Ausgabe noch lesen koennen. */
    private void exited(int code) {
        boolean byUser = view.session().endedAtPrompt() || lastCommand.matches("(?is)(exit|logout|quit)\\b.*");
        if (code == 0 || byUser || disposed) {
            app.workspace().closeTab(this);
            return;
        }
        Button again = Ui.button("New terminal", "fth-rotate-ccw", () -> {
            app.workspace().openTerminal(profile, directory().orElse(startDirectory));
            app.workspace().closeTab(this);
        }, "primary");
        HBox bar = new HBox(10, Ui.label(profile.name() + " ended with code " + code + "."), Ui.spacer(), again,
                Ui.button("Close", null, () -> app.workspace().closeTab(this)));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("terminal-ended");
        bar.setMaxHeight(HBox.USE_PREF_SIZE);
        StackPane.setAlignment(bar, Pos.BOTTOM_CENTER);
        root.getChildren().add(bar);
    }

    // ---------------------------------------------------------------- Steuerung von aussen

    /** Fuehrt den Befehl aus, sobald die Shell zum ersten Mal bereit ist. */
    public void runWhenReady(Function<ShellProfile, String> command) {
        fromEditor = true;
        firstCommand = command;
    }

    private void runFirstCommand() {
        if (firstCommand == null) return;
        String command = firstCommand.apply(profile);
        firstCommand = null;
        view.session().runCommand(command);
    }

    public boolean run(Function<ShellProfile, String> command) {
        if (view.session() == null || !view.session().runCommand(command.apply(profile))) return false;
        fromEditor = true; // erst jetzt: Bei belegtem Terminal galt sonst der laufende Befehl als von hier gestartet
        return true;
    }

    public boolean changeDirectory(Path dir) {
        return view.session() != null && view.session().changeDirectory(dir);
    }

    private String quoteIfNeeded(String path) {
        return profile.quoteIfNeeded(path);
    }

    public void insertPath(Path p) {
        insert(quoteIfNeeded(p.toString()));
    }

    private void insert(String text) {
        if (view.session() == null) return;
        view.session().send(text + " ");
        app.workspace().openTab(this);
        view.requestFocus();
    }

    public boolean isIdle() {
        return view.session() != null && view.session().isAtPrompt();
    }

    public boolean isRunningCommand() {
        return busyProperty().get();
    }

    public ShellProfile profile() { return profile; }
    public TerminalView view() { return view; }
    public void setOnDirectory(Consumer<Path> handler) { onDirectory = handler; }
    public void setOnPrompt(Runnable handler) { onPrompt = handler; }

    /** Meldet jeden fertigen Lauf: Befehl, und ob er geklappt hat. */
    public void setOnRun(BiConsumer<String, Boolean> handler) { onRun = handler; }

    // ---------------------------------------------------------------- Links und Menue

    /** URL im Browser, vorhandene Datei (auch mit ":Zeile") im Editor. */
    private void openLink(String token, String line) {
        if (token.matches("(?i)https?://\\S+")) {
            app.workspace().openUrl(token);
            return;
        }
        Matcher m = FILE_POSITION.matcher(token);
        if (!m.matches() || view.session() == null) return;
        try {
            Path p = view.session().cwdProperty().get().resolve(m.group(1)).normalize();
            if (Files.isDirectory(p)) {
                app.workspace().navigateTo(p);
            } else if (Files.isRegularFile(p)) {
                app.workspace().openFile(p, m.group(2) == null ? 0 : Integer.parseInt(m.group(2)));
            } else if (token.contains(".")) {
                // z. B. "App.java:55" aus einem Stacktrace: Die Datei liegt irgendwo im Projekt
                Path dir = view.session().cwdProperty().get();
                Async.run(() -> OutputLocations.find(line, dir),
                        found -> found.ifPresent(l -> app.workspace().openFile(l.file(), l.line())));
            }
        } catch (InvalidPathException | NumberFormatException ignored) {
            // kein Pfad
        }
    }

    private final class BlockActions implements BlockLayer.Actions {
        @Override
        public void again(Block b) {
            if (!run(shell -> b.command())) app.workspace().toast("The terminal is busy.", Tone.INFO);
        }

        @Override
        public void copyCommand(Block b) {
            Ui.copy(b.command());
            app.workspace().toast("Command copied", Tone.SUCCESS);
        }

        @Override
        public void copyOutput(Block b) {
            String text = view.outputOf(b);
            if (text.isEmpty()) {
                app.workspace().toast("“" + Texts.shorten(oneLine(b.command()), 40) + "” printed nothing.", Tone.INFO);
                return;
            }
            Ui.copy(text);
            app.workspace().toast("Output copied, " + Texts.count((int) text.lines().count(), "line", "lines"), Tone.SUCCESS);
        }

        @Override
        public void showErrors(Block b) {
            List<String> output = view.outputOf(b).lines().toList();
            Path dir = view.session().cwdProperty().get();
            Async.run(() -> OutputLocations.find(output, dir), found -> {
                if (found.isEmpty()) app.workspace().toast("No file locations in this output.", Tone.INFO);
                else app.lastRun.set(new RunResult(Texts.shorten(oneLine(b.command()), 120), b.exitCode(), b.duration(), true, found));
            });
        }
    }

    /** Fuer Tastenkuerzel: previous, next, again, copyOutput. */
    public void command(String name) {
        BlockActions actions = new BlockActions();
        switch (name) {
            case "previous" -> view.stepBlock(-1);
            case "next" -> view.stepBlock(1);
            case "again" -> view.currentBlock().ifPresent(actions::again);
            case "copyOutput" -> view.currentBlock().ifPresent(actions::copyOutput);
            default -> throw new IllegalArgumentException(name);
        }
    }

    private void showMenu(MouseEvent e) {
        MenuItem copy = Ui.menuItem("Copy", "fth-copy", view::copySelection);
        copy.setDisable(!view.hasSelection());
        ContextMenu menu = new ContextMenu(copy,
                Ui.menuItem("Paste", "fth-clipboard", view::paste),
                Ui.menuItem("Select all", "fth-maximize-2", view::selectAll),
                new SeparatorMenuItem(),
                Ui.menuItem("Find …", "fth-search", this::openSearch),
                Ui.menuItem("New terminal here", "fth-plus",
                        () -> app.workspace().openTerminal(profile, directory().orElse(startDirectory))));
        view.blockAt(e).filter(b -> !b.running()).ifPresent(b -> {
            BlockActions actions = new BlockActions();
            menu.getItems().addAll(2, List.of(
                    new SeparatorMenuItem(),
                    Ui.menuItem("Run “" + Texts.shorten(oneLine(b.command()), 30) + "” again", "fth-rotate-ccw", () -> actions.again(b)),
                    Ui.menuItem("Copy output of this command", "fth-clipboard", () -> actions.copyOutput(b))));
        });
        menu.show(view, e.getScreenX(), e.getScreenY());
    }

    // ---------------------------------------------------------------- Suche

    private HBox buildSearch() {
        searchField.setPromptText("Find in terminal");
        searchField.setPrefColumnCount(22);
        searchInfo.setMinWidth(70);
        HBox bar = new HBox(6, searchField, searchInfo,
                Ui.iconButton("fth-chevron-up", "Previous match (Enter)", () -> step(-1)),
                Ui.iconButton("fth-chevron-down", "Next match (Shift+Enter)", () -> step(1)),
                Ui.iconButton("fth-x", "Close (Esc)", this::closeSearch));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("terminal-search");
        bar.setMaxSize(HBox.USE_PREF_SIZE, HBox.USE_PREF_SIZE);
        bar.setVisible(false);
        searchField.textProperty().addListener((o, a, q) -> {
            int n = view.search(q);
            searchInfo.setText(q.isEmpty() ? "" : n == 0 ? "No matches" : Texts.count(n, "match", "matches"));
        });
        searchField.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) step(e.isShiftDown() ? 1 : -1);
            else if (e.getCode() == KeyCode.ESCAPE) closeSearch();
        });
        return bar;
    }

    private void step(int by) {
        int n = view.stepMatch(by);
        if (n > 0) searchInfo.setText("Match " + n);
    }

    public void openSearch() {
        searchBar.setVisible(true);
        Ui.reveal(searchBar, -10, 0);
        searchField.requestFocus();
        searchField.selectAll();
    }

    private void closeSearch() {
        searchBar.setVisible(false);
        searchField.clear();
        view.requestFocus();
    }

    // ---------------------------------------------------------------- Tab

    @Override
    public Node content() { return root; }

    @Override
    public Optional<Path> directory() {
        return Optional.of(view.session() == null ? startDirectory : view.session().cwdProperty().get());
    }

    @Override
    public boolean confirmClose() {
        return !isRunningCommand() || app.workspace().confirm("Close terminal",
                "A command is still running in “" + titleProperty().get() + "”. Close anyway?", "Close");
    }

    @Override
    public void dispose() {
        disposed = true;
        if (runningTask != WorkEvents.Task.OTHER) { // mitten im Build geschlossen: sonst wartete der Companion ewig auf das Ende
            WorkEvents.Finished cut = new WorkEvents.Finished(runningTask, "", false, false, 0, -1, -1, false, () -> { });
            runningTask = WorkEvents.Task.OTHER;
            app.work.tell(l -> l.finished(cut));
        }
        unsubscribe.run();
        app.themes.currentProperty().removeListener(themeListener);
        if (view.session() != null) view.session().close();
    }
}
