package dev.nox.terminal;

import dev.nox.core.Settings;
import dev.nox.ext.AppContext;
import dev.nox.ext.Workspace.Tone;
import dev.nox.ui.NoxTab;
import dev.nox.ui.Ui;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Ein Terminal-Tab: Ansicht, Suche, Kontextmenue und die Verbindung zur Arbeitsflaeche. */
public final class TerminalTab extends NoxTab {
    private static final Pattern FILE_POSITION = Pattern.compile("(.+?)(?::(\\d+))?(?::\\d+)?:?");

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
    private boolean started;
    private boolean visible;

    public TerminalTab(AppContext app, ShellProfile profile, Path directory) {
        super(profile.name(), profile.icon());
        this.app = app;
        this.profile = profile;
        this.startDirectory = directory;
        view = new TerminalView(app.prefs(), app.themes.current());
        searchBar = buildSearch();
        root = new StackPane(view, searchBar);
        StackPane.setAlignment(searchBar, Pos.TOP_RIGHT);

        unsubscribe = app.settings.onChange((Settings s) -> view.apply(s, app.themes.current()));
        themeListener = (o, a, b) -> view.apply(app.prefs(), app.themes.current());
        app.themes.currentProperty().addListener(themeListener);

        view.setOnLink(this::openLink);
        view.setOnMenu(this::showMenu);
        view.setConfirmPaste(text -> app.workspace().confirm("Mehrere Zeilen einfügen",
                "Der Text hat mehrere Zeilen. Jede Zeile kann sofort als Befehl ausgeführt werden.\n\n" + preview(text),
                "Trotzdem einfügen"));
        view.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.F && e.isControlDown() && e.isShiftDown()) {
                openSearch();
                e.consume();
            }
        });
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

    private static String preview(String text) {
        String s = text.strip();
        return s.length() > 400 ? s.substring(0, 400) + " …" : s;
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
        try {
            Path dir = Files.isDirectory(startDirectory) ? startDirectory : Path.of(System.getProperty("user.home"));
            TerminalSession session = view.open(profile, dir);
            session.cwdProperty().addListener((o, a, p) -> directoryChanged(p));
            session.runningProperty().addListener((o, a, r) -> busyProperty().set(r));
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
            view.requestFocus();
        } catch (IOException | RuntimeException e) {
            app.workspace().toast(profile.name() + " konnte nicht gestartet werden: " + e.getMessage(), Tone.ERROR);
            app.workspace().closeTab(this);
        }
    }

    private void directoryChanged(Path dir) {
        if (profile.integrated()) {
            titleProperty().set(dir.getFileName() == null ? dir.toString() : dir.getFileName().toString());
        }
        tooltipProperty().set(profile.name() + "\n" + dir);
        onDirectory.accept(dir);
    }

    private void commandFinished(TerminalSession.CommandResult r) {
        int limit = app.prefs().terminal.notifyAfterSeconds;
        boolean away = !visible || root.getScene() == null || !root.getScene().getWindow().isFocused();
        if (limit <= 0 || !away || r.duration().toSeconds() < limit) return;
        String time = r.duration().toMinutes() > 0
                ? r.duration().toMinutes() + " min " + r.duration().toSecondsPart() + " s" : r.duration().toSeconds() + " s";
        app.workspace().toast(titleProperty().get() + ": Befehl " + (r.exitCode() == 0 ? "fertig" : "fehlgeschlagen")
                + " nach " + time, r.exitCode() == 0 ? Tone.SUCCESS : Tone.WARNING);
    }

    private void exited(int code) {
        if (code != 0) app.workspace().toast(profile.name() + " wurde mit Code " + code + " beendet.", Tone.INFO);
        app.workspace().closeTab(this);
    }

    // ---------------------------------------------------------------- Steuerung von aussen

    /** Fuehrt den Befehl aus, sobald die Shell zum ersten Mal bereit ist. */
    public void runWhenReady(Function<ShellProfile, String> command) {
        firstCommand = command;
    }

    private void runFirstCommand() {
        if (firstCommand == null) return;
        String command = firstCommand.apply(profile);
        firstCommand = null;
        view.session().runCommand(command);
    }

    public boolean run(Function<ShellProfile, String> command) {
        return view.session() != null && view.session().runCommand(command.apply(profile));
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

    // ---------------------------------------------------------------- Links und Menue

    /** URL im Browser, vorhandene Datei (auch mit ":Zeile") im Editor. */
    private void openLink(String token) {
        if (token.matches("(?i)https?://\\S+")) {
            app.workspace().openUrl(token);
            return;
        }
        Matcher m = FILE_POSITION.matcher(token);
        if (!m.matches() || view.session() == null) return;
        try {
            Path p = view.session().cwdProperty().get().resolve(m.group(1)).normalize();
            if (Files.isDirectory(p)) app.workspace().navigateTo(p);
            else if (Files.isRegularFile(p)) {
                app.workspace().openFile(p, m.group(2) == null ? 0 : Integer.parseInt(m.group(2)));
            }
        } catch (InvalidPathException | NumberFormatException ignored) {
            // kein Pfad
        }
    }

    private void showMenu(MouseEvent e) {
        MenuItem copy = item("Kopieren", "fth-copy", view::copySelection);
        copy.setDisable(!view.hasSelection());
        ContextMenu menu = new ContextMenu(copy,
                item("Einfügen", "fth-clipboard", view::paste),
                item("Alles auswählen", "fth-maximize-2", view::selectAll),
                new SeparatorMenuItem(),
                item("Suchen …", "fth-search", this::openSearch),
                item("Neues Terminal hier", "fth-plus",
                        () -> app.workspace().openTerminal(profile, directory().orElse(startDirectory))));
        menu.show(view, e.getScreenX(), e.getScreenY());
    }

    private static MenuItem item(String text, String icon, Runnable action) {
        MenuItem i = new MenuItem(text, Ui.icon(icon));
        i.setOnAction(e -> action.run());
        return i;
    }

    // ---------------------------------------------------------------- Suche

    private HBox buildSearch() {
        searchField.setPromptText("Im Terminal suchen");
        searchField.setPrefColumnCount(22);
        searchInfo.setMinWidth(70);
        HBox bar = new HBox(6, searchField, searchInfo,
                Ui.iconButton("fth-chevron-up", "Vorheriger Treffer (Enter)", () -> step(-1)),
                Ui.iconButton("fth-chevron-down", "Nächster Treffer (Umschalt+Enter)", () -> step(1)),
                Ui.iconButton("fth-x", "Schließen (Esc)", this::closeSearch));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("terminal-search");
        bar.setMaxSize(HBox.USE_PREF_SIZE, HBox.USE_PREF_SIZE);
        bar.setVisible(false);
        searchField.textProperty().addListener((o, a, q) -> {
            int n = view.search(q);
            searchInfo.setText(q.isEmpty() ? "" : n == 0 ? "Keine Treffer" : n + " Treffer");
        });
        searchField.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) step(e.isShiftDown() ? 1 : -1);
            else if (e.getCode() == KeyCode.ESCAPE) closeSearch();
        });
        return bar;
    }

    private void step(int by) {
        int n = view.stepMatch(by);
        if (n > 0) searchInfo.setText("Treffer " + n);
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
        return !isRunningCommand() || app.workspace().confirm("Terminal schließen",
                "In „" + titleProperty().get() + "“ läuft noch ein Befehl. Trotzdem beenden?", "Beenden");
    }

    @Override
    public void dispose() {
        unsubscribe.run();
        app.themes.currentProperty().removeListener(themeListener);
        if (view.session() != null) view.session().close();
    }
}
