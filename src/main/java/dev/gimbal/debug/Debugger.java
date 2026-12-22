package dev.gimbal.debug;

import dev.gimbal.core.Async;
import dev.gimbal.core.PathUtil;
import dev.gimbal.core.Texts;
import dev.gimbal.debug.Backend.Frame;
import dev.gimbal.debug.Backend.Step;
import dev.gimbal.debug.Backend.Stop;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.lsp.LspService;
import dev.gimbal.lsp.LspSession;
import dev.gimbal.terminal.TerminalTab;
import dev.gimbal.ui.PaletteItem;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.value.ChangeListener;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Startet Programme unter dem Debugger und haelt fest, wo sie stehen. Nur auf dem JavaFX-Thread benutzen.
 * Das Programm laeuft in einem gewoehnlichen Terminal, Ein- und Ausgabe bleiben also dort. Java spricht ueber JDI,
 * Python, JavaScript, TypeScript und Go ueber einen Debug-Adapter (siehe {@link DapLaunch}).
 */
public final class Debugger {
    public enum State { IDLE, STARTING, RUNNING, PAUSED }

    /** @param line ab 1 */
    public record Location(Path file, int line) {}

    private static final int SERVER_SECONDS = 120;

    private final AppContext app;
    private final ReadOnlyObjectWrapper<State> state = new ReadOnlyObjectWrapper<>(State.IDLE);
    private final ReadOnlyObjectWrapper<Stop> stop = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyObjectWrapper<Location> location = new ReadOnlyObjectWrapper<>();
    private Backend session;
    /** Solange true, wartet der Start einer Sitzung ueber einen Adapter noch auf die Verbindung. */
    private volatile boolean connecting;
    private int frame;
    private Path root;
    private Path lastFile;
    /** Quellpfade, deren Datei schon gesucht wurde. */
    private final Map<String, Optional<Path>> files = new HashMap<>();
    private TerminalTab terminal;
    /** Was das Terminal nach dem Debuggen beendet, etwa "exit"; leer = Strg+C genuegt. */
    private String quit = "";
    private final ChangeListener<Boolean> terminalListener = (o, a, busy) -> {
        if (busy) return;
        if (state.get() == State.STARTING && session == null && connecting) {
            // Das Programm ist zu Ende, bevor der Adapter sich verbinden konnte, etwa wegen eines Syntaxfehlers
            connecting = false;
            failed("The program ended before the debugger could connect. Its output is in the terminal.");
        } else if (session != null && (state.get() == State.STARTING || session instanceof DapSession)) {
            // Zu Ende, ohne sich je gemeldet zu haben, etwa weil java einen Fehler meldet; ein Adapter merkt es nicht immer selbst
            session.stop();
        }
    };

    public Debugger(AppContext app) {
        this.app = app;
        app.breakpoints.onChange(this::sendBreakpoints);
    }

    public ReadOnlyObjectProperty<State> stateProperty() { return state.getReadOnlyProperty(); }
    ReadOnlyObjectProperty<Stop> stopProperty() { return stop.getReadOnlyProperty(); }

    /** Stelle im gewaehlten Aufruf, an der das Programm steht; null = laeuft oder unbekannt. */
    public ReadOnlyObjectProperty<Location> locationProperty() { return location.getReadOnlyProperty(); }

    public boolean active() {
        return state.get() != State.IDLE;
    }

    public boolean paused() {
        return state.get() == State.PAUSED;
    }

    /** Lassen sich in Dateien dieser Sprache (ID aus languages.json) Haltepunkte setzen? */
    public static boolean supports(String languageId) {
        return DapLaunch.supports(languageId);
    }

    /** Laesst sich diese Datei selbst unter dem Debugger starten? */
    public static boolean canDebug(Path file) {
        return file != null && DapLaunch.debuggable(file);
    }

    /** Wie {@link #canDebug}, fuer Pakete, die den Debugger nur ueber den AppContext kennen. */
    public boolean handles(Path file) {
        return canDebug(file);
    }

    private void tell(String text, Tone tone) {
        app.workspace().toast(text, tone);
    }

    // ---------------------------------------------------------------- Starten

    /**
     * @param open die Datei im Editor, null = keine. Python, JavaScript, TypeScript und Go starten die Datei selbst;
     *             bei Java zaehlt ohne main das zuletzt gestartete oder einzige Programm
     */
    public void start(Path open) {
        if (active()) {
            if (paused()) resume();
            else tell("The debugger is already running. Stop it first.", Tone.INFO);
            return;
        }
        if (!app.workspace().saveAll()) return;
        Path script = open != null && canDebug(open) && !isJava(open) ? open
                : open == null && lastFile != null && !isJava(lastFile) && Files.isRegularFile(lastFile) ? lastFile : null;
        if (script != null) {
            launchAdapter(script);
            return;
        }
        Path folder = open != null ? PathUtil.folderOf(open) : app.workspace().directoryProperty().get();
        if (folder == null) return;
        Path before = lastFile;
        Async.run(() -> candidates(open, folder, before), found -> {
            if (found.isEmpty()) tell("No Java program with a main method found here.", Tone.INFO);
            else if (found.size() == 1) launch(found.get(0));
            else app.workspace().choose("Debug which program?", found.stream().map(f -> new PaletteItem(Texts.name(f),
                        String.valueOf(f.getParent()), "fth-crosshair", "", () -> launch(f))).toList());
        });
    }

    private static boolean isJava(Path file) {
        // Kotlin und Groovy laufen ueber den Java-Debugger, nicht ueber einen Adapter
        return "java".equals(DapLaunch.extension(file)) || JvmLanguages.handles(file);
    }

    private static List<Path> candidates(Path open, Path folder, Path before) throws IOException {
        if (open != null && hasMain(open)) return List.of(open);
        Path project = projectOf(folder);
        if (before != null && before.startsWith(project) && hasMain(before)) return List.of(before);
        List<Path> found = new ArrayList<>();
        for (Path f : JavaLaunch.sources(project)) if (hasMain(f)) found.add(f);
        return found;
    }

    private static boolean hasMain(Path file) {
        try {
            if (!Files.isRegularFile(file)) return false;
            String text = Files.readString(file);
            return JvmLanguages.handles(file) ? JvmLanguages.mainClass(file, text).isPresent() : JavaLaunch.mainClass(file, text).isPresent();
        } catch (IOException e) {
            return false; // gesperrt oder kein UTF-8
        }
    }

    /** Naechster Ordner mit einer Projektdatei; sonst der Ordner selbst. Dort startet das Programm. */
    private static Path projectOf(Path folder) {
        for (Path p = folder; p != null && !PathUtil.neverAProject(p); p = p.getParent()) {
            for (String marker : new String[]{"pom.xml", "build.gradle", "build.gradle.kts"}) {
                if (Files.exists(p.resolve(marker))) return p;
            }
        }
        return folder;
    }

    private void launch(Path file) {
        lastFile = file;
        files.clear();
        state.set(State.STARTING);
        Path project = projectOf(PathUtil.folderOf(file));
        root = project;
        boolean single = project.equals(PathUtil.folderOf(file)) && !Files.exists(project.resolve("pom.xml"))
                && !Files.exists(project.resolve("build.gradle")) && !Files.exists(project.resolve("build.gradle.kts"));
        if (JvmLanguages.handles(file)) {
            // Kotlin und Groovy: mit ihrem eigenen Compiler, der Java-Debugger haelt trotzdem darin an
            Async.run(() -> JvmLanguages.launch(file, app.dirs.root().resolve("debug").resolve("classes"), project), this::begin, t -> failed(Texts.message(t)));
            return;
        }
        if (single) {
            Async.run(() -> {
                Path classes = JavaLaunch.compile(file, app.dirs.root().resolve("debug").resolve("classes"));
                return new JavaLaunch(Path.of(System.getProperty("java.home"), "bin", "java"), List.of(classes.toString()),
                        JavaLaunch.mainClass(file, Files.readString(file)).orElseThrow(), project);
            }, this::begin, t -> failed(Texts.message(t)));
            return;
        }
        askServer(file, project, SERVER_SECONDS * 5);
    }

    /** Der Sprachserver sucht JDK und Projekt im Hintergrund; so lange wird kurz gewartet. */
    private void askServer(Path file, Path project, int tries) {
        if (state.get() != State.STARTING) return; // inzwischen abgebrochen
        LspService.Support support = app.lsp.supportFor(file, "java");
        switch (support.need()) {
            case PREPARING -> {
                if (tries <= 0) {
                    failed("The Java language server did not get ready.");
                    return;
                }
                PauseTransition later = new PauseTransition(Duration.millis(200));
                later.setOnFinished(e -> askServer(file, project, tries - 1));
                later.play();
            }
            case RUNNING -> whenReady(support.session(), file, project, SERVER_SECONDS);
            case TRUST -> failed("Open a Java file of this project and choose “Trust” first. Debugging builds and runs it.");
            case INSTALL -> failed("Debugging a project needs Java support. Open a Java file and choose “Set up”.");
            default -> failed("Debugging a project needs the Java language server. Turn it on in the settings under Editor.");
        }
    }

    private void failed(String reason) {
        state.set(State.IDLE);
        tell(reason, Tone.WARNING);
    }

    private void whenReady(LspSession server, Path file, Path project, int seconds) {
        if (state.get() != State.STARTING) return; // inzwischen abgebrochen
        if (server.state() == LspSession.State.FAILED || seconds <= 0) {
            failed("The Java language server is not ready: " + server.message());
            return;
        }
        if (server.state() == LspSession.State.STARTING) {
            if (seconds == SERVER_SECONDS) tell("Java is still getting ready, the debugger starts right after.", Tone.INFO);
            PauseTransition later = new PauseTransition(Duration.seconds(1));
            later.setOnFinished(e -> whenReady(server, file, project, seconds - 1));
            later.play();
            return;
        }
        boolean test = file.toString().replace('\\', '/').contains("/src/test/");
        server.build().thenCompose(ok -> server.classpath(file, test).thenApply(path -> {
            if (path.isEmpty()) throw new IllegalStateException("The project's class path is unknown.");
            return Map.entry(ok, path);
        })).whenComplete((built, error) -> Platform.runLater(() -> {
            if (state.get() != State.STARTING) return;
            if (error != null) {
                Throwable cause = error.getCause() == null ? error : error.getCause();
                failed("Building failed: " + Texts.message(cause));
                return;
            }
            if (!built.getKey() && !app.workspace().confirm("Debug", "The project has errors. Parts that don't compile will fail when they run. Debug anyway?", "Debug")) {
                state.set(State.IDLE);
                return;
            }
            Path java = app.lsp.java().newestJdk().orElse(Path.of(System.getProperty("java.home"))).resolve("bin").resolve("java");
            Async.run(() -> new JavaLaunch(java, built.getValue(), JavaLaunch.mainClass(file, Files.readString(file)).orElseThrow(), project),
                    this::begin, t -> failed(Texts.message(t)));
        }));
    }

    private void begin(JavaLaunch launch) {
        if (state.get() != State.STARTING) return;
        Path arguments = app.dirs.root().resolve("debug").resolve("launch.args");
        Events events = new Events();
        var points = app.breakpoints.snapshot();
        Async.run(() -> {
            DebugSession s = DebugSession.listen(events, Breakpoints.forSession(points));
            launch.writeArguments(arguments, s.agent());
            return s;
        }, s -> {
            events.own = s;
            session = s;
            if (state.get() != State.STARTING) {
                s.stop();
                return;
            }
            forgetTerminal();
            terminal = app.workspace().runInTerminal(launch.directory(), shell -> launch.command(shell, arguments));
            terminal.busyProperty().addListener(terminalListener);
        }, t -> failed(Texts.message(t)));
    }

    // ---------------------------------------------------------------- Starten ueber einen Debug-Adapter

    private void launchAdapter(Path file) {
        lastFile = file;
        files.clear();
        root = PathUtil.folderOf(file);
        state.set(State.STARTING);
        Async.run(() -> DapLaunch.forFile(file), this::beginAdapter, this::missing);
    }

    private void missing(Throwable t) {
        state.set(State.IDLE);
        if (t instanceof DapLaunch.Missing m && !m.install.isEmpty()) {
            if (app.workspace().confirm("Debug", m.getMessage() + " Install it now? This runs: " + m.install, "Install in terminal")) {
                Path home = Path.of(System.getProperty("user.home"));
                app.workspace().runInTerminal(home, shell -> m.install);
            }
            return;
        }
        tell(Texts.message(t), Tone.WARNING);
    }

    private void beginAdapter(DapLaunch launch) {
        if (state.get() != State.STARTING) return;
        Events events = new Events();
        var points = app.breakpoints.snapshot();
        quit = launch.quit();
        connecting = true;
        forgetTerminal();
        terminal = app.workspace().runInTerminal(launch.directory(), launch::command);
        terminal.busyProperty().addListener(terminalListener);
        Async.run(() -> DapSession.connect(launch, events, points, () -> connecting), s -> {
            connecting = false;
            events.own = s;
            session = s;
            if (state.get() != State.STARTING) {
                s.stop();
                return;
            }
            s.begin();
        }, t -> {
            if (!connecting) return; // schon gemeldet oder abgebrochen
            connecting = false;
            failed("The " + launch.language() + " debugger could not connect: " + Texts.message(t));
        });
    }

    private void forgetTerminal() {
        if (terminal != null) terminal.busyProperty().removeListener(terminalListener);
        terminal = null;
    }

    /** Verbindet sich mit einem Programm, das schon auf einen Debugger wartet. */
    public void attach() {
        if (active()) {
            tell("The debugger is already running. Stop it first.", Tone.INFO);
            return;
        }
        String port = app.workspace().prompt("Attach debugger", "Port of a Java program started with -agentlib:jdwp=transport=dt_socket,server=y,suspend=n,address=5005", "5005").orElse("");
        if (port.isEmpty()) return;
        if (!port.matches("\\d{1,5}") || Integer.parseInt(port) > 65_535) {
            tell("“" + port + "” is not a port.", Tone.WARNING);
            return;
        }
        attach(Integer.parseInt(port));
    }

    void attach(int port) {
        files.clear();
        state.set(State.STARTING);
        root = projectOf(app.workspace().directoryProperty().get());
        Events events = new Events();
        var points = app.breakpoints.snapshot();
        Async.run(() -> DebugSession.attach(events, Breakpoints.forSession(points), DebugSession.LOCAL, port), s -> {
            events.own = s;
            session = s;
            s.begin();
        }, t -> failed("Nothing answers on port " + port + ". " + Texts.message(t)));
    }

    private void sendBreakpoints() {
        // Die Sitzung arbeitet Auftraege der Reihe nach ab, bei zwei schnellen Klicks gilt also der letzte
        if (session != null) session.updateBreakpoints(app.breakpoints.snapshot());
    }

    // ---------------------------------------------------------------- Rueckmeldungen

    /** Meldungen einer Sitzung; was eine schon beendete noch schickt, zaehlt nicht mehr. */
    private final class Events implements Backend.Listener {
        private Backend own;

        private void later(Runnable r) {
            Platform.runLater(() -> {
                if (own == null || own == session) r.run();
            });
        }

        @Override
        public void connected() {
            later(() -> {
                state.set(State.RUNNING);
                if (app.breakpoints.isEmpty()) tell("No breakpoints set. Click left of a line number to add one.", Tone.INFO);
            });
        }

        @Override
        public void stopped(Stop now) {
            later(() -> {
                state.set(State.PAUSED);
                stop.set(now);
                // Der erste Aufruf mit eigener Quelle; darueber liegt oft Code aus Bibliotheken
                choose(now, 0, now.reason().startsWith(Backend.Stop.BREAKPOINT) || now.step(), projectTop());
                if (!now.step()) app.workspace().bringToFront(null); // bei Schritten ist man schon da
            });
        }

        @Override
        public void resumed() {
            later(() -> {
                state.set(State.RUNNING);
                location.set(null);
                stop.set(null);
            });
        }

        @Override
        public void ended(String reason) {
            later(() -> {
                boolean adapter = session instanceof DapSession;
                session = null;
                // Haengt ein Adapter nur am Programm, laeuft es nach dem Trennen weiter; dann wie mit Strg+C beenden
                if (adapter && terminal != null && terminal.isRunningCommand()) terminal.view().session().send("\u0003");
                // Die PowerShell Editor Services sind selbst die Konsole im Terminal; nach dem Skript beenden sie sich nicht von selbst
                if (adapter && terminal != null && terminal.view().session() != null && !quit.isEmpty()) terminal.view().session().send(quit + "\r");
                forgetTerminal();
                location.set(null);
                stop.set(null);
                state.set(State.IDLE);
                if (!reason.isEmpty()) tell(reason, Tone.WARNING);
            });
        }
    }

    /**
     * @param anywhere false = nur Dateien im Projekt; bei einer Ausnahme zeigt ein Adapter sonst gern zuerst die
     *                 Quelle der Laufzeit, etwa runtime/panic.go von Go
     */
    private void choose(Stop now, int index, boolean anywhere, Path top) {
        if (index >= now.frames().size()) {
            if (!anywhere) {
                choose(now, 0, true, top);
                return;
            }
            frame = 0;
            location.set(null);
            return;
        }
        find(now.frames().get(index), file -> {
            if (stop.get() != now) return;
            if (file.isPresent() && (anywhere || file.get().startsWith(top))) select(now.frames().get(index));
            else choose(now, index + 1, anywhere, top);
        });
    }

    /** Das Repository um den gestarteten Ordner, sonst der Ordner selbst. */
    private Path projectTop() {
        Path base = root;
        try {
            base = root.toRealPath();
        } catch (IOException | RuntimeException e) {
            // der Ordner ist inzwischen weg; dann eben so
        }
        Path start = base;
        return dev.gimbal.git.GitService.findRoot(start).filter(r -> !PathUtil.neverAProject(r)).orElse(start);
    }

    /** Zeigt einen Aufruf aus der Liste: seine Stelle im Editor und seine Variablen. */
    void select(Frame f) {
        frame = f.index();
        find(f, file -> {
            if (!paused() || frame != f.index()) return;
            if (file.isEmpty()) {
                location.set(null);
                return;
            }
            app.workspace().openFile(file.get(), f.line());
            location.set(new Location(file.get(), f.line()));
        });
    }

    int selected() {
        return frame;
    }

    /** Sucht die Datei zu "demo/App.java" im Projekt. */
    private void find(Frame f, java.util.function.Consumer<Optional<Path>> then) {
        if (f.source().isEmpty() || f.line() < 1) {
            then.accept(Optional.empty());
            return;
        }
        Optional<Path> known = files.get(f.source());
        if (known != null) {
            then.accept(known);
            return;
        }
        Path base = root;
        Path started = lastFile;
        Async.run(() -> {
            if (!f.source().endsWith(".java")) return existing(f.source());
            if (started != null && isJava(started) && Breakpoints.sourceOf(started).equals(f.source())) return Optional.of(started);
            Path wanted = Path.of(f.source());
            // Wie LspService: Bei Maven-Modulen liegt die Quelle oft im Nachbarmodul
            Path top = dev.gimbal.git.GitService.findRoot(base).filter(r -> !PathUtil.neverAProject(r)).orElse(base);
            return JavaLaunch.sources(top).stream().filter(p -> p.endsWith(wanted)).findFirst();
        }, found -> {
            files.put(f.source(), found);
            then.accept(found);
        });
    }

    /** Adapter melden volle Pfade, Java nur den Pfad ab dem Paket. */
    private static Optional<Path> existing(String source) {
        try {
            Path p = Path.of(source);
            return p.isAbsolute() && Files.isRegularFile(p) ? Optional.of(p.toRealPath()) : Optional.empty();
        } catch (InvalidPathException | IOException e) {
            return Optional.empty(); // etwa "node:internal/…"
        }
    }

    // ---------------------------------------------------------------- Steuern

    public void resume() {
        if (paused() && session != null) session.resume();
    }

    public void pause() {
        if (state.get() == State.RUNNING && session != null) session.pause();
    }

    public void over() { step(Step.OVER); }

    public void into() { step(Step.INTO); }

    public void out() { step(Step.OUT); }

    private void step(Step how) {
        if (paused() && session != null) session.step(how);
        else tell("The program is not paused. Set a breakpoint and start the debugger.", Tone.INFO);
    }

    public void stop() {
        connecting = false;
        if (session != null) session.stop();
        else if (active()) state.set(State.IDLE); // noch beim Uebersetzen oder Verbinden
    }

    // ---------------------------------------------------------------- Werte

    CompletableFuture<List<Values.Variable>> variables() {
        return session == null ? CompletableFuture.completedFuture(List.of()) : session.variables(frame);
    }

    CompletableFuture<List<Values.Variable>> children(Values.Variable v) {
        return session == null || v.handle() == null ? CompletableFuture.completedFuture(List.of()) : session.expand(v);
    }

    /** "name = wert" fuer die Anzeige unter der Maus; leer, wenn der Ausdruck hier nichts bedeutet. */
    public CompletableFuture<Optional<String>> evaluate(String expression) {
        if (!paused() || session == null || expression.isBlank()) return CompletableFuture.completedFuture(Optional.empty());
        // Java kann nur Namen, Felder und Aufrufe ohne Parameter; ein Adapter rechnet selbst
        if (session instanceof DebugSession && !Values.isExpression(expression)) return CompletableFuture.completedFuture(Optional.empty());
        return session.evaluate(frame, expression).thenApply(v -> v.map(x -> x.name() + " = " + x.value()));
    }
}
