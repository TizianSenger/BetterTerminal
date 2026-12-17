package dev.gimbal.terminal;

import com.jediterm.core.typeahead.TerminalTypeAheadManager;
import com.jediterm.core.util.TermSize;
import com.jediterm.terminal.RequestOrigin;
import com.jediterm.terminal.TerminalDisplay;
import com.jediterm.terminal.TerminalExecutorServiceManager;
import com.jediterm.terminal.TerminalStarter;
import com.jediterm.terminal.TtyBasedArrayDataStream;
import com.jediterm.terminal.model.JediTerminal;
import com.jediterm.terminal.model.StyleState;
import com.jediterm.terminal.model.TerminalTextBuffer;
import com.pty4j.PtyProcess;
import com.pty4j.PtyProcessBuilder;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.LongSupplier;

/**
 * Ein laufender Shell-Prozess samt Emulator. Die Properties aendern sich nur auf dem JavaFX-Thread.
 */
public final class TerminalSession {

    /** Ergebnis eines Befehls, gemeldet durch die Shell-Integration. */
    public record CommandResult(int exitCode, Duration duration) {}

    private final ShellProfile profile;
    private final PtyProcess process;
    private final TerminalTextBuffer buffer;
    private final JediTerminal terminal;
    private final TerminalStarter starter;
    private final SessionExecutors executors = new SessionExecutors();

    private final ReadOnlyObjectWrapper<Path> cwd = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyBooleanWrapper running = new ReadOnlyBooleanWrapper(false);
    private boolean atPrompt;
    private long commandStart;
    /** Absolute Zeile des Cursors, aus Sicht der Ansicht; erst sie kennt den verworfenen Verlauf. */
    private LongSupplier cursorRow = () -> -1;
    private long promptRow = -1;
    private long inputRow = -1;
    private int inputColumn = -1;
    /** Befehl, den Gimbal selbst abgeschickt hat; leer, wenn getippt wurde. */
    private String submitted = "";
    private String submitting = "";
    /** Letzter Befehl laut Verlauf der Shell, mehrzeilige ganz. */
    private String historyEntry = "";
    private boolean endedAtPrompt;
    private boolean submittingSoon;
    private Consumer<CommandResult> onCommandFinished = r -> {};
    private Runnable onPrompt = () -> {};
    private Runnable onCommandStarted = () -> {};

    public TerminalSession(ShellProfile profile, Map<String, String> extraEnv, Path startDir, TermSize size,
                           int scrollback, TerminalDisplay display) throws IOException {
        this.profile = profile;
        Map<String, String> env = new HashMap<>(System.getenv());
        env.put("TERM", "xterm-256color");
        env.put("COLORTERM", "truecolor");
        env.put("TERM_PROGRAM", "gimbal");
        SearchPath.update(env); // auch Programme, die seit dem Start von Gimbal installiert wurden
        addBundledJava(env);
        env.putAll(extraEnv);
        env.putAll(profile.env());

        process = new PtyProcessBuilder()
                .setCommand(profile.commandIn(startDir).toArray(String[]::new))
                .setDirectory(profile.startsInsideLinux(startDir) ? System.getProperty("user.home") : startDir.toString())
                .setEnvironment(env)
                .setInitialColumns(size.getColumns())
                .setInitialRows(size.getRows())
                .setUseWinConPty(true)
                .start();

        StyleState style = new StyleState();
        buffer = new TerminalTextBuffer(size.getColumns(), size.getRows(), style, scrollback);
        terminal = new JediTerminal(display, buffer, style);
        terminal.addCustomCommandListener(this::onShellMessage);
        PtyConnector connector = new PtyConnector(process);
        // Type-ahead wird nicht benutzt: Alle Eingaben gehen mit userInput=false raus.
        starter = new TerminalStarter(terminal, connector, new TtyBasedArrayDataStream(connector),
                new TerminalTypeAheadManager(new NoTypeAhead()), executors);
        cwd.set(startDir);
    }

    /** Auf Rechnern ohne Java sollen "java" und F5 trotzdem gehen: das mitgelieferte ans Ende des PATH. */
    private static void addBundledJava(Map<String, String> env) {
        String exe = ShellRegistry.isWindows() ? "java.exe" : "java";
        Path bin = Path.of(System.getProperty("java.home"), "bin");
        if (ShellRegistry.findOnPath(exe).isPresent() || !Files.exists(bin.resolve(exe))) return;
        String key = SearchPath.pathKey(env);
        env.merge(key, bin.toString(), (old, add) -> old + File.pathSeparator + add);
    }

    /** Startet das Lesen. {@code onExit} bekommt den Exit-Code auf dem JavaFX-Thread. */
    public void start(IntConsumer onExit) {
        executors.emulator.execute(() -> {
            int code = -1;
            try {
                starter.start();
                code = process.waitFor();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                int exit = code;
                Platform.runLater(() -> {
                    endedAtPrompt = atPrompt;
                    atPrompt = false;
                    running.set(false);
                    onExit.accept(exit);
                });
            }
        });
    }

    /** {@code OSC 1341;gimbal-prompt;<exit>;<ordner>}. Ein Ordnername darf selbst Semikolons enthalten. */
    private void onShellMessage(List<String> args) {
        if (args.size() >= 2 && "gimbal-command".equals(args.get(0))) {
            String command = unescape(String.join(";", args.subList(1, args.size())));
            Platform.runLater(() -> historyEntry = command);
            return;
        }
        if (args.size() < 3 || !"gimbal-prompt".equals(args.get(0))) return;
        int exit = parseInt(args.get(1));
        String dir = String.join(";", args.subList(2, args.size()));
        long row = cursorRow.getAsLong(); // sofort lesen: gleich danach schreibt die Shell ihren Prompt
        Platform.runLater(() -> {
            promptRow = row;
            inputRow = -1;
            inputColumn = -1;
            try {
                Path p = Path.of(dir);
                if (p.isAbsolute()) cwd.set(p.normalize());
            } catch (InvalidPathException ignored) {
                // Ordner der Shell hat keine Entsprechung im Dateisystem
            }
            atPrompt = true;
            if (running.get()) {
                running.set(false);
                onCommandFinished.accept(new CommandResult(exit, Duration.ofNanos(System.nanoTime() - commandStart)));
            }
            onPrompt.run();
        });
    }

    /** Umbrueche kommen als {@code \n}, Schraegstriche doppelt. */
    static String unescape(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                out.append(n == 'n' ? '\n' : n);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Schickt Eingaben an die Shell. */
    public void send(String text) {
        if (text.isEmpty() || !isAlive()) return;
        noteInputStart();
        if (text.indexOf('\r') >= 0) markCommandStarted();
        starter.sendString(text, false);
    }

    public void send(byte[] bytes) {
        noteInputStart();
        starter.sendBytes(bytes, false);
    }

    /** Beim ersten Tastendruck steht der Cursor genau hinter dem Prompt, egal wie der aussieht. */
    private void noteInputStart() {
        if (!atPrompt || inputColumn >= 0) return;
        inputRow = cursorRow.getAsLong();
        inputColumn = terminal.getCursorX() - 1;
    }

    /** Nach einer neuen Breite stimmen gemerkte Zeilen nicht mehr. @param prompt neue Zeile des Prompts, -1 = unbekannt */
    void rowsMoved(long prompt) {
        promptRow = prompt;
        inputRow = -1;
        inputColumn = -1;
    }

    private void markCommandStarted() {
        if (!atPrompt) return;
        atPrompt = false;
        submitted = submitting;
        commandStart = System.nanoTime();
        onCommandStarted.run();
        running.set(true);
    }

    /** True, wenn die Shell nachweislich auf einen Befehl wartet (und nicht gerade vim laeuft). */
    public boolean isAtPrompt() {
        return atPrompt && !buffer.isUsingAlternateBuffer();
    }

    /** Wechselt den Ordner der Shell. False, wenn gerade ein Programm laeuft. */
    public boolean changeDirectory(Path dir) {
        return runCommand(profile.cdCommand(dir));
    }

    @SuppressWarnings("PMD.UnusedAssignment") // die Aktion nach der Pause und der naechste Aufruf lesen das Feld
    public boolean runCommand(String command) {
        if (!isAtPrompt() || submittingSoon) return false;
        submittingSoon = true; // ein zweiter Befehl in dieser Pause landete sonst beim Programm, das der erste startet
        starter.sendString(profile.clearLine(), false);
        // Kurz warten, sonst liest die Konsole Esc + erstes Zeichen als Alt-Kombination.
        PauseTransition gap = new PauseTransition(javafx.util.Duration.millis(60));
        gap.setOnFinished(e -> {
            submittingSoon = false;
            if (!isAlive()) return;
            submitting = command.strip();
            send(command.replace("\r\n", "\n").replace('\n', '\r') + "\r"); // jede Zeile wie mit Enter getippt
            submitting = "";
        });
        gap.play();
        return true;
    }

    public void resize(TermSize size) {
        starter.postResize(size, RequestOrigin.User);
    }

    public void close() {
        starter.requestEmulatorStop();
        starter.close();
        executors.shutdownWhenAllExecuted();
    }

    void setCursorRow(LongSupplier source) { cursorRow = source; }
    /** Zeile, in der der letzte Prompt begann; -1 = unbekannt. */
    long promptRow() { return promptRow; }
    /** Wo die Eingabe beginnt; -1 = unbekannt. */
    long inputRow() { return inputRow; }
    int inputColumn() { return inputColumn; }
    String submitted() { return submitted; }
    String historyEntry() { return historyEntry; }
    /** Ob die Shell gerade auf Eingabe wartete, als sie endete, etwa bei Strg+D. */
    boolean endedAtPrompt() { return endedAtPrompt; }

    public ShellProfile profile() { return profile; }
    public TerminalTextBuffer buffer() { return buffer; }
    public JediTerminal terminal() { return terminal; }
    public boolean isAlive() { return process.isAlive(); }
    public ReadOnlyObjectProperty<Path> cwdProperty() { return cwd.getReadOnlyProperty(); }
    public ReadOnlyBooleanProperty runningProperty() { return running.getReadOnlyProperty(); }
    public void setOnCommandFinished(Consumer<CommandResult> handler) { onCommandFinished = handler; }
    /** Laeuft, unmittelbar bevor ein Befehl abgeschickt wird. */
    public void setOnCommandStarted(Runnable handler) { onCommandStarted = handler; }
    public void setOnPrompt(Runnable handler) { onPrompt = handler; }

    private static final class SessionExecutors implements TerminalExecutorServiceManager {
        private final ScheduledExecutorService single =
                Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("gimbal-tty-", 0).factory());
        private final ExecutorService emulator =
                Executors.newCachedThreadPool(Thread.ofPlatform().daemon().name("gimbal-emulator-", 0).factory());

        @Override
        public ScheduledExecutorService getSingleThreadScheduledExecutor() { return single; }

        @Override
        public ExecutorService getUnboundedExecutorService() { return emulator; }

        @Override
        public void shutdownWhenAllExecuted() {
            single.shutdown();
            emulator.shutdown();
        }
    }
}
