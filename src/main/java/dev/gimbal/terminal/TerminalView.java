package dev.gimbal.terminal;

import com.jediterm.core.input.InputEvent;
import com.jediterm.core.input.MouseEvent.Type;
import com.jediterm.core.input.MouseWheelEvent;
import com.jediterm.core.util.TermSize;
import com.jediterm.terminal.CursorShape;
import com.jediterm.terminal.TerminalDisplay;
import com.jediterm.terminal.TextStyle;
import com.jediterm.terminal.emulator.mouse.MouseButtonCodes;
import com.jediterm.terminal.emulator.mouse.MouseButtonModifierFlags;
import com.jediterm.terminal.emulator.mouse.MouseEventProcessingSettings;
import com.jediterm.terminal.emulator.mouse.MouseFormat;
import com.jediterm.terminal.emulator.mouse.MouseMode;
import com.jediterm.terminal.model.TerminalLine;
import com.jediterm.terminal.model.TerminalSelection;
import com.jediterm.terminal.model.TerminalTextBuffer;
import com.jediterm.terminal.model.TextBufferChangesListener;
import com.jediterm.terminal.util.CharUtils;
import dev.gimbal.core.Settings;
import dev.gimbal.core.Texts;
import dev.gimbal.core.Settings.CursorStyle;
import dev.gimbal.terminal.CommandBlocks.Block;
import dev.gimbal.theme.Theme;
import dev.gimbal.ui.Ui;
import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.Clipboard;
import javafx.scene.input.InputMethodRequests;
import javafx.scene.input.InputMethodTextRun;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.FontSmoothingType;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Zeichnet den Textpuffer einer {@link TerminalSession} auf ein Canvas und leitet Tastatur und Maus weiter.
 *
 * <p>Zeilen werden durchgehend gezaehlt ("absolute Zeile"), damit Auswahl und Suchtreffer stehen
 * bleiben, waehrend unten neue Ausgabe dazukommt. Gezeichnet wird nur bei Aenderungen.
 */
public final class TerminalView extends Region {
    private static final double PAD = TerminalPainter.PAD;
    private static final double MIN_FRAME_MS = 12;

    /** Treffer der Suche; kann ueber einen Zeilenumbruch gehen. */
    private record Match(Cell from, Cell to) {}

    /** Eine Ausgabezeile, auch wenn sie am Fensterrand auf mehrere Bildschirmzeilen umbricht. */
    private record LogicalLine(long firstRow, int width, String text) {
        Cell cell(int offset) {
            return new Cell(firstRow + offset / width, offset % width);
        }
    }

    @SuppressWarnings("PMD.OverrideBothEqualsAndHashCodeOnComparable") // ein Record hat beides schon
    private record Cell(long row, int col) implements Comparable<Cell> {
        @Override
        public int compareTo(Cell o) {
            return row != o.row ? Long.compare(row, o.row) : Integer.compare(col, o.col);
        }
    }

    private final Canvas canvas = new Canvas();
    private final Rectangle cursorNode = new Rectangle();
    private final ScrollBar scrollBar = new ScrollBar();
    private final TerminalPainter painter = TerminalPainter.in(this);
    private final Display display = new Display();
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("");

    private TerminalSession session;
    private Theme theme;
    private Settings settings;

    // volatile: Der Emulator-Thread liest die Groesse beim Antworten auf Abfragen der Programme.
    private volatile int cols;
    private volatile int rows;

    // Ansicht
    private volatile int scrollOffset;
    private long lastBase;
    private volatile long discarded;
    private Cell selAnchor;
    private Cell selHead;
    private int clickCount;
    private boolean selecting;
    private double dragX;
    private double dragY;
    private final Timeline dragScroll = new Timeline(new KeyFrame(Duration.millis(50), e -> scrollWhileDragging()));
    /** Was das Eingabefenster fuer Chinesisch, Japanisch oder Koreanisch gerade zusammensetzt. */
    private final Label composing = new Label();
    private List<Match> matches = List.of();
    private volatile int currentMatch = -1;
    private String searched = "";
    private boolean updatingScrollBar;
    private double cursorX;
    private double cursorY;

    private final BlockLayer layer = new BlockLayer(painter, this::requestPaint, this::jumpTo);
    private final PauseTransition remapDelay = new PauseTransition(Duration.millis(250));
    /** Zwischen neuer Breite und dem Wiederfinden der Bloecke liegen ihre Zeilen falsch. */
    private volatile boolean remapping;
    private volatile int runningOffset = -1;
    /** Wie viele Zeilen des wartenden Prompts ueber der Eingabe stehen; gilt bei jeder Breite. */
    private volatile int promptAbove;

    private final AtomicBoolean paintQueued = new AtomicBoolean();
    private long lastPaint;
    private final PauseTransition resizeDelay = new PauseTransition(Duration.millis(60));
    private final Timeline blink = new Timeline();
    private Timeline glide;

    private BiConsumer<String, String> onLink = (token, line) -> {};
    private Predicate<String> confirmPaste = s -> true;
    private Runnable onBell = () -> {};
    private Consumer<MouseEvent> onMenu = e -> {};

    public TerminalView(Settings settings, Theme theme) {
        getStyleClass().add("terminal-view");
        setFocusTraversable(true);
        cursorNode.setMouseTransparent(true);
        cursorNode.setManaged(false);
        cursorNode.setVisible(false);
        scrollBar.setOrientation(Orientation.VERTICAL);
        scrollBar.getStyleClass().add("terminal-scroll-bar");
        scrollBar.setCursor(Cursor.DEFAULT);
        scrollBar.setVisible(false);
        getChildren().addAll(canvas, cursorNode);
        getChildren().addAll(layer.nodes());
        getChildren().add(scrollBar);
        setCursor(Cursor.TEXT);

        apply(settings, theme);
        resizeDelay.setOnFinished(e -> sendResize());
        remapDelay.setOnFinished(e -> remapBlocks());
        focusedProperty().addListener((o, a, focused) -> restartBlink());
        sceneProperty().addListener((o, a, scene) -> {
            restartBlink();
            if (scene == null) layer.stopClock();
            requestPaint();
        });
        scrollBar.valueProperty().addListener((o, a, v) -> {
            if (!updatingScrollBar) setScrollOffset((int) Math.round(scrollBar.getMax() - v.doubleValue()));
        });
        addEventHandler(KeyEvent.KEY_PRESSED, this::onKeyPressed);
        addEventHandler(KeyEvent.KEY_TYPED, this::onKeyTyped);
        addEventHandler(MouseEvent.MOUSE_PRESSED, this::onMousePressed);
        addEventHandler(MouseEvent.MOUSE_DRAGGED, this::onMouseDragged);
        addEventHandler(MouseEvent.MOUSE_RELEASED, this::onMouseReleased);
        addEventHandler(MouseEvent.MOUSE_MOVED, this::onMouseMoved);
        addEventHandler(MouseEvent.MOUSE_EXITED, e -> {
            if (layer.hover(null)) requestPaint();
        });
        addEventHandler(ScrollEvent.SCROLL, this::onScroll);
        dragScroll.setCycleCount(Animation.INDEFINITE);
        composing.getStyleClass().add("terminal-composing");
        composing.setManaged(false);
        composing.setMouseTransparent(true);
        composing.setVisible(false);
        getChildren().add(composing);
        setInputMethodRequests(new ImeRequests());
        setOnInputMethodTextChanged(e -> {
            if (session != null && !e.getCommitted().isEmpty()) type(e.getCommitted());
            compose(e.getComposed().stream().map(InputMethodTextRun::getText).collect(Collectors.joining()));
        });
        focusedProperty().addListener((o, a, focused) -> {
            if (!focused) compose("");
        });
    }

    private void compose(String text) {
        composing.setText(text);
        composing.setVisible(!text.isEmpty());
        if (text.isEmpty()) return;
        composing.setStyle("-fx-font-family:\"" + settings.terminal.fontFamily.replace("\"", "") + "\";-fx-font-size:" + settings.terminal.fontSize + "px;");
        composing.applyCss();
        composing.autosize();
        composing.relocate(Math.max(0, Math.min(cursorNode.getX(), getWidth() - composing.getWidth())), cursorNode.getY());
    }

    /** Sagt dem Eingabefenster des Systems, wo der Cursor steht. Ohne diese Angabe erscheint es gar nicht. */
    private final class ImeRequests implements InputMethodRequests {
        @Override
        public Point2D getTextLocation(int offset) {
            Point2D p = localToScreen(cursorNode.getX(), cursorNode.getY() + painter.cellHeight());
            return p == null ? Point2D.ZERO : p;
        }

        @Override
        public int getLocationOffset(int x, int y) { return 0; }

        @Override
        public void cancelLatestCommittedText() {
            // die Shell hat es schon
        }

        @Override
        public String getSelectedText() { return selectedText(); }
    }

    // ---------------------------------------------------------------- Aufbau

    /** Einstellungen und Farben uebernehmen; auch waehrend die Session laeuft. */
    public void apply(Settings s, Theme t) {
        settings = s;
        theme = t;
        painter.apply(s, t);
        layer.apply(t);
        cursorNode.setFill(Color.web(t.cursor()));
        restartBlink();
        requestLayout();
        requestPaint();
    }

    /** Startet die Shell. Erst aufrufen, wenn das Element eine Groesse hat. */
    public TerminalSession open(ShellProfile profile, Map<String, String> env, Path dir) throws IOException {
        computeGrid();
        session = new TerminalSession(profile, env, dir, new TermSize(cols, rows), settings.terminal.scrollback, display);
        TerminalTextBuffer buffer = session.buffer();
        buffer.addModelListener(this::requestPaint);
        buffer.addChangesListener(new TextBufferChangesListener() {
            @Override
            public void linesDiscardedFromHistory(List<TerminalLine> lines) {
                discarded += lines.size(); // laeuft immer unter der Puffersperre
            }

            @Override
            public void historyCleared() {
                Platform.runLater(layer.blocks()::clear);
            }

            @Override
            public void widthResized() {
                remapping = true; // sofort, noch unter der Puffersperre: Das naechste Bild kaeme sonst mit alten Zeilen
                Platform.runLater(() -> {
                    session.rowsMoved(-1);
                    remapDelay.playFromStart();
                });
            }
        });
        session.setCursorRow(this::mark);
        lastBase = base();
        return session;
    }

    private void computeGrid() {
        cols = Math.max(10, (int) ((getWidth() - 2 * PAD) / painter.cellWidth()));
        rows = Math.max(3, (int) ((getHeight() - 2 * PAD) / painter.cellHeight()));
    }

    @Override
    protected void layoutChildren() {
        double w = getWidth();
        double h = getHeight();
        if (w <= 0 || h <= 0) return;
        canvas.setWidth(w);
        canvas.setHeight(h);
        double barW = 10;
        scrollBar.resizeRelocate(w - barW - 1, 2, barW, h - 4);
        int oldCols = cols;
        int oldRows = rows;
        computeGrid();
        if (session != null && (oldCols != cols || oldRows != rows)) resizeDelay.playFromStart();
        requestPaint();
    }

    private void sendResize() {
        clearSelection();
        session.resize(new TermSize(cols, rows));
    }

    // ---------------------------------------------------------------- Zeichnen

    /** Von jedem Thread aus aufrufbar; fasst viele Aenderungen zu einem Bild zusammen. */
    public void requestPaint() {
        if (paintQueued.compareAndSet(false, true)) Platform.runLater(this::paintSoon);
    }

    private void paintSoon() {
        double since = (System.nanoTime() - lastPaint) / 1e6;
        if (since >= MIN_FRAME_MS) {
            paint();
        } else {
            PauseTransition wait = new PauseTransition(Duration.millis(MIN_FRAME_MS - since));
            wait.setOnFinished(e -> paint());
            wait.play();
        }
    }

    private void paint() {
        paintQueued.set(false);
        lastPaint = System.nanoTime();
        if (getScene() == null || canvas.getWidth() <= 0) return;
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.setFill(painter.background());
        g.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
        if (session == null) return;

        TerminalTextBuffer buffer = session.buffer();
        g.setFontSmoothingType(FontSmoothingType.LCD);
        buffer.lock();
        try {
            followHistory(buffer);
            int visible = Math.min(rows, buffer.getHeight());
            long base = base();
            if (!remapping && session.isAtPrompt()) promptAbove = linesAbove(session.promptRow(), logicalLine(mark()).firstRow);
            boolean showBlocks = settings.terminal.blocks && !remapping && !buffer.isUsingAlternateBuffer();
            BlockLayer.Viewport port = new BlockLayer.Viewport(base - scrollOffset, visible, mark(), canvas.getWidth());
            if (showBlocks) layer.paintBehind(g, port);
            for (int row = 0; row < visible; row++) {
                int index = row - scrollOffset;
                paintLine(g, buffer.getLine(index), row, base + index);
            }
            if (showBlocks) {
                layer.paintFront(g, port, row -> painter.x(lineText(row).stripTrailing().length()));
                layer.place(port);
                g.setFontSmoothingType(FontSmoothingType.LCD);
            } else {
                layer.hide();
            }
            placeCursor(visible);
            updateScrollBar(buffer);
        } finally {
            buffer.unlock();
        }
    }

    private long base() {
        return session.buffer().getHistoryLinesCount() + discarded;
    }

    /** Wer hochgescrollt hat, soll dort bleiben, auch wenn unten neue Zeilen dazukommen. */
    private void followHistory(TerminalTextBuffer buffer) {
        long base = base();
        if (scrollOffset > 0 && base > lastBase) scrollOffset += (int) (base - lastBase);
        lastBase = base;
        scrollOffset = Math.max(0, Math.min(scrollOffset, buffer.getHistoryLinesCount()));
    }

    private void paintLine(GraphicsContext g, TerminalLine line, int row, long absRow) {
        double y = PAD + row * painter.cellHeight();
        int[] x = {0};
        line.forEachEntry(entry -> {
            int len = entry.getLength();
            Color back = painter.background(entry.getStyle());
            if (back != null) {
                g.setFill(back);
                g.fillRect(painter.x(x[0]), y, painter.x(x[0] + len) - painter.x(x[0]), painter.cellHeight());
            }
            x[0] += len;
        });
        paintMarks(g, absRow, y);
        x[0] = 0;
        line.forEachEntry(entry -> {
            if (!entry.isNul() && !entry.getStyle().hasOption(TextStyle.Option.HIDDEN)) {
                painter.paintText(g, entry.getText().toString(), entry.getStyle(), x[0], y);
            }
            x[0] += entry.getLength();
        });
    }

    private void paintMarks(GraphicsContext g, long absRow, double y) {
        for (int i = 0; i < matches.size(); i++) {
            Match m = matches.get(i);
            g.setFill(Color.web(theme.warning(), i == currentMatch ? 0.6 : 0.25));
            fillRange(g, m.from, m.to, absRow, y);
        }
        if (!hasSelection()) return;
        g.setFill(painter.selection());
        fillRange(g, selectionStart(), selectionEnd(), absRow, y);
    }

    private void fillRange(GraphicsContext g, Cell a, Cell b, long absRow, double y) {
        if (absRow < a.row || absRow > b.row) return;
        int from = absRow == a.row ? a.col : 0;
        int to = absRow == b.row ? b.col : cols;
        g.fillRect(painter.x(from), y, painter.x(to) - painter.x(from), painter.cellHeight());
    }

    // ---------------------------------------------------------------- Befehle als Bloecke

    /** Unmittelbar bevor die Eingabe abgeschickt wird. @return der Befehl, soweit schon zu lesen */
    String commandStarted() {
        LogicalLine line = logicalLine(mark());
        long start = session.inputRow();
        boolean known = start >= line.firstRow && session.inputColumn() >= 0;
        runningOffset = known ? (int) (start - line.firstRow) * line.width + session.inputColumn() : -1;
        int cursor = (int) (mark() - line.firstRow) * line.width + session.terminal().getCursorX() - 1;
        // Nur bis zum Cursor: Dahinter kann ein Vorschlag der Shell stehen, der gleich verschwindet
        String typed = line.text.substring(0, Math.max(0, Math.min(cursor, line.text.length())));
        layer.blocks().started(session.promptRow(), linesAbove(session.promptRow(), line.firstRow), line.firstRow, typed.stripTrailing());
        layer.started();
        select(null);
        if (!session.submitted().isEmpty()) return session.submitted();
        return runningOffset >= 0 && runningOffset <= typed.length() ? typed.substring(runningOffset).strip() : "";
    }

    /** Zeilen zwischen Beginn des Prompts und Eingabe, am Rand umgebrochene als eine gezaehlt. */
    private int linesAbove(long prompt, long input) {
        if (!CommandBlocks.plausiblePrompt(prompt, input)) return 0;
        int above = 0;
        for (long row = prompt; row < input; row++) {
            if (!wrapsIntoNext(row)) above++;
        }
        return above;
    }

    /** Der naechste Prompt steht da. @param exitKnown false bei Shells, die keinen Exit-Code melden */
    Optional<Block> commandFinished(TerminalSession.CommandResult r, boolean exitKnown) {
        Block b = layer.blocks().running().orElse(null);
        if (b == null) return Optional.empty();
        long next = session.promptRow() >= 0 ? session.promptRow() : mark();
        String text = logicalLine(b.input()).text.stripTrailing();
        String command = runningOffset >= 0 && runningOffset <= text.length() ? text.substring(runningOffset)
                : text.replaceFirst("^.*?[>$#] ?", "");
        String submitted = session.submitted();
        if (!submitted.isEmpty() && !command.strip().equals(submitted)) {
            // In einem frischen Terminal kann der Befehl schneller sein als der Prompt: Zeile nachtraeglich suchen
            boolean found = false;
            for (long row = b.first(); row < next; row++) {
                LogicalLine line = logicalLine(row);
                if (line.firstRow != row || !line.text.stripTrailing().endsWith(submitted)) continue;
                text = line.text.stripTrailing();
                command = submitted;
                layer.blocks().correctInput(row, linesAbove(b.first(), row));
                found = true;
                break;
            }
            // fish zeichnet eine lange Zeile beim Neuzeichnen mit Cursorbewegungen statt mit Umbruch am Rand; dann sind
            // die Zeilen nicht als umgebrochen markiert, und erst aneinandergehaengt steht der Befehl ganz da
            // Mehrzeilig: Auf dem Bildschirm steht hinter dem Prompt nur die erste Zeile, der Rest in Folgezeilen
            String firstLine = submitted.lines().findFirst().orElse("").strip();
            for (long row = b.first(); !found && !firstLine.isEmpty() && !firstLine.equals(submitted) && row < next; row++) {
                LogicalLine line = logicalLine(row);
                if (line.firstRow != row || !line.text.stripTrailing().endsWith(firstLine)) continue;
                text = line.text.stripTrailing();
                command = submitted;
                layer.blocks().correctInput(row, linesAbove(b.first(), row));
                found = true;
            }
            for (long row = b.first(); !found && row < next; row++) {
                StringBuilder joined = new StringBuilder();
                for (long r2 = row; r2 < next && r2 < row + 50; r2++) {
                    joined.append(lineText(r2));
                    if (!joined.toString().stripTrailing().endsWith(submitted)) continue;
                    text = joined.toString().stripTrailing();
                    command = submitted;
                    layer.blocks().correctInput(row, linesAbove(b.first(), row));
                    found = true;
                    break;
                }
            }
        }
        Optional<Block> done = layer.blocks().finished(next, text, whole(command.strip(), session.historyEntry()), r.exitCode(), exitKnown, r.duration());
        layer.blocks().verify(base() - session.buffer().getHistoryLinesCount(), row -> logicalLine(row).text.stripTrailing());
        requestPaint();
        return done;
    }

    /** Vom Bildschirm ist nur die erste Zeile sicher; passt der Eintrag aus dem Verlauf dazu, gilt der ganze. */
    static String whole(String firstLine, String entry) {
        return !firstLine.isEmpty() && entry.length() > firstLine.length() && entry.startsWith(firstLine) ? entry.strip() : firstLine;
    }

    /** Die neue Breite hat alle Zeilen verschoben; Bloecke anhand ihrer Befehlszeile wiederfinden. */
    private void remapBlocks() {
        remapping = false;
        List<String> lines = new ArrayList<>();
        List<Long> rowsOf = new ArrayList<>();
        TerminalTextBuffer buffer = session.buffer();
        buffer.lock();
        try {
            long end = base() + buffer.getHeight();
            long cursor = logicalLine(mark()).firstRow;
            int current = 0;
            for (long row = base() - buffer.getHistoryLinesCount(); row < end; row++) {
                if (row == cursor) current = lines.size();
                lines.add(logicalLine(row).text.stripTrailing());
                rowsOf.add(row);
                while (wrapsIntoNext(row)) row++;
            }
            long prompt = rowsOf.get(Math.max(0, current - promptAbove));
            layer.blocks().remap(lines, rowsOf, prompt);
            if (session.isAtPrompt()) session.rowsMoved(prompt);
        } finally {
            buffer.unlock();
        }
        matches = find(searched); // die Treffer stehen jetzt in anderen Zeilen
        currentMatch = Math.min(currentMatch, matches.size() - 1);
        layer.hover(null);
        layer.select(null);
        requestPaint();
    }

    /** Ausgabe eines Befehls, ohne die Befehlszeile selbst. */
    String outputOf(Block b) {
        List<String> all = linesSince(b.input(), Integer.MAX_VALUE, b.running() ? Long.MAX_VALUE : b.last() + 1);
        return String.join(System.lineSeparator(), all.subList(Math.min(1, all.size()), all.size())).stripTrailing();
    }

    List<Block> blocks() {
        return layer.blocks().all();
    }

    /** Der angewaehlte Befehl, sonst der letzte fertige. */
    Optional<Block> currentBlock() {
        if (layer.selected() != null) return Optional.of(layer.selected());
        return blocks().stream().filter(b -> !b.running()).reduce((a, b) -> b);
    }

    Optional<Block> blockAt(MouseEvent e) {
        return session == null ? Optional.empty() : layer.blocks().at(cellAt(e.getX(), e.getY()).row);
    }

    /** Springt zum vorigen (-1) oder naechsten (+1) Befehl; hinter dem letzten geht es zurueck zum Prompt. */
    void stepBlock(int by) {
        if (session == null || !settings.terminal.blocks) return;
        Optional<Block> target = layer.blocks().step(layer.selected(), by);
        if (target.isPresent()) {
            jumpTo(target.get());
        } else if (by > 0) {
            select(null);
            setScrollOffset(0);
        }
    }

    private void jumpTo(Block b) {
        if (b == null) return;
        select(b);
        long index = b.first() - base();
        boolean whole = index + scrollOffset >= 0 && Math.min(b.last(), base() + rows) - base() + scrollOffset < rows;
        if (!whole) setScrollOffset((int) Math.max(0, 1 - index));
        requestPaint();
    }

    private void select(Block b) {
        if (layer.select(b)) requestPaint();
    }

    void setBlockActions(BlockLayer.Actions a) {
        layer.setActions(a);
    }

    // ---------------------------------------------------------------- Cursor

    private CursorStyle cursorStyle() {
        CursorStyle requested = display.shape;
        return requested != null ? requested : settings.terminal.cursorStyle;
    }

    private void placeCursor(int visibleRows) {
        int col = Math.min(session.terminal().getCursorX() - 1, cols - 1);
        int row = session.terminal().getCursorY() - 1 + scrollOffset;
        boolean wasVisible = cursorNode.isVisible();
        boolean show = display.cursorVisible && session.isAlive() && row >= 0 && row < visibleRows;
        cursorNode.setVisible(show);
        if (!show) return;

        CursorStyle style = cursorStyle();
        painter.shape(cursorNode, style);
        double x = painter.x(col);
        double y = painter.cursorY(row, style);
        if (Double.compare(x, cursorX) == 0 && Double.compare(y, cursorY) == 0 && wasVisible) return;
        boolean sameRow = Double.compare(y, cursorY) == 0;
        cursorX = x;
        cursorY = y;
        if (glide != null) glide.stop();
        if (settings.appearance.animations && wasVisible && sameRow) {
            glide = new Timeline(new KeyFrame(Duration.millis(70),
                    new KeyValue(cursorNode.xProperty(), x, Interpolator.EASE_OUT)));
            glide.play();
        } else {
            cursorNode.setX(x);
        }
        cursorNode.setY(y);
        restartBlink();
    }

    private void restartBlink() {
        blink(blink, cursorNode, cursorStyle(), isFocused() && settings.terminal.cursorBlink && getScene() != null);
        if (!isFocused()) cursorNode.setOpacity(0.3);
    }

    /** Laesst den Cursor blinken oder zeigt ihn ruhig an. */
    static void blink(Timeline blink, Rectangle cursor, CursorStyle style, boolean blinking) {
        blink.stop();
        double on = style == CursorStyle.BLOCK ? 0.55 : 1;
        cursor.setOpacity(on);
        if (!blinking) return;
        blink.getKeyFrames().setAll(
                new KeyFrame(Duration.ZERO, new KeyValue(cursor.opacityProperty(), on)),
                new KeyFrame(Duration.millis(550), new KeyValue(cursor.opacityProperty(), on)),
                new KeyFrame(Duration.millis(650), new KeyValue(cursor.opacityProperty(), 0)),
                new KeyFrame(Duration.millis(1050), new KeyValue(cursor.opacityProperty(), 0)),
                new KeyFrame(Duration.millis(1150), new KeyValue(cursor.opacityProperty(), on)));
        blink.setCycleCount(Animation.INDEFINITE);
        blink.play();
    }

    // ---------------------------------------------------------------- Scrollen

    @SuppressWarnings("PMD.UnusedAssignment") // der Listener der Leiste liest das Feld dazwischen
    private void updateScrollBar(TerminalTextBuffer buffer) {
        int history = buffer.getHistoryLinesCount();
        updatingScrollBar = true;
        scrollBar.setVisible(history > 0);
        scrollBar.setMax(history);
        scrollBar.setVisibleAmount(history == 0 ? 0 : (double) history * rows / (history + rows));
        scrollBar.setValue(history - scrollOffset);
        updatingScrollBar = false;
    }

    private void setScrollOffset(int offset) {
        if (session == null) return;
        int clamped = Math.max(0, Math.min(offset, session.buffer().getHistoryLinesCount()));
        if (clamped == scrollOffset) return;
        scrollOffset = clamped;
        requestPaint();
    }

    private void onScroll(ScrollEvent e) {
        if (session == null || e.getDeltaY() == 0) return;
        e.consume();
        if (e.isControlDown()) return;
        int lines = (int) Math.signum(e.getDeltaY()) * Math.max(1, (int) Math.round(Math.abs(e.getDeltaY()) / 40 * 3));
        boolean forApp = display.mouseMode != MouseMode.MOUSE_REPORTING_NONE && !e.isShiftDown()
                || session.buffer().isUsingAlternateBuffer();
        if (forApp) {
            int code = lines > 0 ? MouseButtonCodes.SCROLLDOWN : MouseButtonCodes.SCROLLUP;
            forward(new MouseWheelEvent(code, 0, -lines), cellAt(e.getX(), e.getY()));
        } else {
            setScrollOffset(scrollOffset + lines);
        }
    }

    // ---------------------------------------------------------------- Maus

    private Cell cellAt(double x, double y) {
        int col = (int) Math.max(0, Math.min(cols, Math.round((x - PAD) / painter.cellWidth())));
        int row = (int) Math.max(0, Math.min(rows - 1, Math.floor((y - PAD) / painter.cellHeight())));
        return new Cell(base() + row - scrollOffset, col);
    }

    private void forward(com.jediterm.core.input.MouseEvent event, Cell c) {
        int row = (int) (c.row - base()) + scrollOffset;
        session.terminal().onMouseEvent(Math.min(c.col, cols - 1), row, event, new MouseEventProcessingSettings(
                true, session.buffer().isUsingAlternateBuffer(), true));
    }

    private boolean reportsMouse(MouseEvent e) {
        return display.mouseMode != MouseMode.MOUSE_REPORTING_NONE && !e.isShiftDown() && scrollOffset == 0;
    }

    private static int buttonCode(MouseButton b) {
        return switch (b) {
            case PRIMARY -> MouseButtonCodes.LEFT;
            case MIDDLE -> MouseButtonCodes.MIDDLE;
            case SECONDARY -> MouseButtonCodes.RIGHT;
            default -> MouseButtonCodes.NONE;
        };
    }

    private void report(Type type, MouseEvent e) {
        int mods = (e.isAltDown() ? MouseButtonModifierFlags.MOUSE_BUTTON_META_FLAG : 0)
                | (e.isControlDown() ? MouseButtonModifierFlags.MOUSE_BUTTON_CTRL_FLAG : 0);
        forward(new com.jediterm.core.input.MouseEvent(type, buttonCode(e.getButton()), mods),
                cellAt(e.getX() - painter.cellWidth() / 2, e.getY()));
    }

    private void onMousePressed(MouseEvent e) {
        requestFocus();
        if (session == null || e.getX() >= scrollBar.getLayoutX() && scrollBar.isVisible()) return;
        if (e.getButton() == MouseButton.PRIMARY && e.isControlDown()) {
            String link = tokenAt(e.getX(), e.getY());
            if (link != null) onLink.accept(link, logicalLine(cellAt(e.getX(), e.getY()).row).text.stripTrailing());
            return;
        }
        if (reportsMouse(e)) {
            report(Type.PRESSED, e);
            return;
        }
        if (e.getButton() == MouseButton.PRIMARY) {
            Cell c = cellAt(e.getX(), e.getY());
            clickCount = e.getClickCount();
            if (e.isShiftDown() && selAnchor != null) {
                selHead = c;
            } else {
                selAnchor = c;
                selHead = c;
                if (clickCount == 2) selectWord(cellAt(e.getX() - painter.cellWidth() / 2, e.getY()));
                if (clickCount >= 3) selectLine(c);
            }
            selecting = true;
            requestPaint();
        } else if (e.getButton() == MouseButton.SECONDARY) {
            onMenu.accept(e);
        }
    }

    private void onMouseDragged(MouseEvent e) {
        if (session == null) return;
        if (!selecting) {
            if (reportsMouse(e)) report(Type.DRAGGED, e);
            return;
        }
        if (clickCount > 1) return;
        dragX = e.getX();
        dragY = e.getY();
        boolean outside = dragY < 0 || dragY > getHeight();
        if (outside) dragScroll.play();
        else dragScroll.stop();
        selHead = cellAt(dragX, dragY);
        requestPaint();
    }

    /** Laeuft weiter, solange die Maus ueber den Rand hinaus gezogen ist; je weiter, desto schneller. */
    private void scrollWhileDragging() {
        if (!selecting || session == null) {
            dragScroll.stop();
            return;
        }
        double beyond = dragY < 0 ? -dragY : dragY - getHeight();
        int lines = 1 + (int) Math.min(9, beyond / 25);
        setScrollOffset(scrollOffset + (dragY < 0 ? lines : -lines));
        selHead = cellAt(dragX, dragY);
        requestPaint();
    }

    private void onMouseReleased(MouseEvent e) {
        dragScroll.stop();
        if (session == null) return;
        if (selecting) {
            selecting = false;
            if (settings.terminal.copyOnSelect && hasSelection()) copySelection();
        } else if (reportsMouse(e)) {
            report(Type.RELEASED, e);
        }
    }

    private void onMouseMoved(MouseEvent e) {
        boolean idle = !selecting && !remapping && settings.terminal.blocks;
        if (layer.hover(idle ? blockAt(e).orElse(null) : null)) {
            layer.setAgainEnabled(session != null && session.isAtPrompt());
            requestPaint();
        }
        setCursor(e.isControlDown() && tokenAt(e.getX(), e.getY()) != null ? Cursor.HAND : Cursor.TEXT);
        if (session != null && reportsMouse(e)) report(Type.MOVED, e);
    }

    /** Das zusammenhaengende Wort unter der Maus, z. B. eine URL oder ein Dateipfad. */
    private String tokenAt(double x, double y) {
        if (session == null) return null;
        Cell c = cellAt(x - painter.cellWidth() / 2, y);
        LogicalLine line = logicalLine(c.row);
        String text = line.text;
        int[] range = wordAt(text, (int) (c.row - line.firstRow) * line.width + c.col);
        if (range == null) return null;
        String token = text.substring(range[0], range[1]).replaceAll("[.,;:]+$", "");
        return token.isEmpty() ? null : token;
    }

    static int[] wordAt(String text, int col) {
        if (col >= text.length() || isDelimiter(text.charAt(col))) return null;
        int a = col;
        int b = col;
        while (a > 0 && !isDelimiter(text.charAt(a - 1))) a--;
        while (b < text.length() && !isDelimiter(text.charAt(b))) b++;
        return new int[]{a, b};
    }

    private static boolean isDelimiter(char c) {
        return Character.isWhitespace(c) || c == 0 || "\"'`<>|()[]{}".indexOf(c) >= 0;
    }

    private void selectWord(Cell c) {
        int[] range = wordAt(lineText(c.row), c.col);
        if (range == null) return;
        selAnchor = new Cell(c.row, range[0]);
        selHead = new Cell(c.row, range[1]);
    }

    private void selectLine(Cell c) {
        selAnchor = new Cell(c.row, 0);
        selHead = new Cell(c.row, cols);
    }

    // ---------------------------------------------------------------- Auswahl, Kopieren, Suchen

    public boolean hasSelection() {
        return selAnchor != null && selHead != null && selAnchor.compareTo(selHead) != 0;
    }

    private Cell selectionStart() {
        return selAnchor.compareTo(selHead) <= 0 ? selAnchor : selHead;
    }

    private Cell selectionEnd() {
        return selAnchor.compareTo(selHead) <= 0 ? selHead : selAnchor;
    }

    public void clearSelection() {
        selAnchor = null;
        selHead = null;
        requestPaint();
    }

    public void selectAll() {
        selAnchor = new Cell(discarded, 0);
        selHead = new Cell(base() + session.buffer().getHeight() - 1, cols);
        requestPaint();
    }

    private boolean wrapsIntoNext(long absRow) {
        TerminalTextBuffer buffer = session.buffer();
        long index = absRow - base();
        return index >= -buffer.getHistoryLinesCount() && index < buffer.getHeight() - 1
                && buffer.getLine((int) index).isWrapped();
    }

    private LogicalLine logicalLine(long absRow) {
        TerminalTextBuffer buffer = session.buffer();
        buffer.lock();
        try {
            int width = buffer.getWidth();
            long first = absRow;
            while (wrapsIntoNext(first - 1)) first--;
            StringBuilder text = new StringBuilder();
            long row = first;
            while (true) {
                String part = lineText(row);
                boolean more = wrapsIntoNext(row);
                text.append(part, 0, Math.min(part.length(), width));
                if (!more) break;
                // Auffuellen, damit sich Positionen einfach in Zeile und Spalte umrechnen lassen
                text.append(" ".repeat(Math.max(0, width - part.length())));
                row++;
            }
            return new LogicalLine(first, width, text.toString());
        } finally {
            buffer.unlock();
        }
    }

    private String lineText(long absRow) {
        TerminalTextBuffer buffer = session.buffer();
        buffer.lock();
        try {
            long index = absRow - base();
            if (index < -buffer.getHistoryLinesCount() || index >= buffer.getHeight()) return "";
            return buffer.getLine((int) index).getText().replace(CharUtils.NUL_CHAR, ' ');
        } finally {
            buffer.unlock();
        }
    }

    /** Merkt sich die Zeile des Cursors, um spaeter die Ausgabe ab hier zu lesen. */
    long mark() {
        return base() + session.terminal().getCursorY() - 1;
    }

    /** Ausgabe seit einer Marke; am Fensterrand umgebrochene Zeilen kommen als eine. */
    List<String> linesSince(long mark, int limit) {
        return linesSince(mark, limit, Long.MAX_VALUE);
    }

    /** @param until erste Zeile, die nicht mehr dazugehoert */
    private List<String> linesSince(long mark, int limit, long until) {
        TerminalTextBuffer buffer = session.buffer();
        List<String> lines = new ArrayList<>();
        buffer.lock();
        try {
            long row = Math.max(mark, base() - buffer.getHistoryLinesCount());
            long end = Math.min(until, base() + buffer.getHeight());
            while (row < end && lines.size() < limit) {
                lines.add(logicalLine(row).text.stripTrailing());
                while (wrapsIntoNext(row)) row++;
                row++;
            }
        } finally {
            buffer.unlock();
        }
        return lines;
    }

    public String selectedText() {
        if (!hasSelection()) return "";
        Cell a = selectionStart();
        Cell b = selectionEnd();
        TerminalTextBuffer buffer = session.buffer();
        StringBuilder out = new StringBuilder();
        buffer.lock();
        try {
            for (long r = a.row; r <= b.row; r++) {
                String text = lineText(r);
                int from = Math.min(r == a.row ? a.col : 0, text.length());
                int to = Math.max(from, Math.min(r == b.row ? b.col : text.length(), text.length()));
                String part = text.substring(from, to).replace(String.valueOf(CharUtils.DWC), "");
                long index = r - base();
                boolean wrapped = index >= -buffer.getHistoryLinesCount() && index < buffer.getHeight()
                        && buffer.getLine((int) index).isWrapped();
                out.append(wrapped ? part : part.stripTrailing());
                if (r < b.row && !wrapped) out.append(System.lineSeparator());
            }
        } finally {
            buffer.unlock();
        }
        return out.toString();
    }

    public void copySelection() {
        String text = selectedText();
        if (text.isEmpty()) return;
        Ui.copy(text);
    }

    public void paste() {
        String text = Clipboard.getSystemClipboard().getString();
        if (text != null) paste(text);
    }

    public void paste(String text) {
        if (session == null || text.isEmpty()) return;
        String clean = pasted(text);
        boolean multiline = clean.indexOf('\r') >= 0;
        if (multiline && !display.bracketedPaste && settings.terminal.warnOnMultilinePaste
                && !confirmPaste.test(text)) return;
        setScrollOffset(0);
        if (display.bracketedPaste) {
            session.send(("\u001b[200~" + clean + "\u001b[201~").getBytes(StandardCharsets.UTF_8));
        } else {
            session.send(clean);
        }
    }

    /**
     * Was beim Einfuegen ankommt. Eine einzelne Zeile verliert ihr Ende samt Umbruch, wie mit "trimPaste" in Windows
     * Terminal: Von einer Webseite kopiert, liefe der Befehl sonst schon beim Einfuegen los, ohne jede Rueckfrage.
     */
    static String pasted(String text) {
        String clean = sanitizePaste(text);
        String trimmed = clean.stripTrailing();
        return trimmed.indexOf('\r') >= 0 ? clean : trimmed;
    }

    /** Ohne Steuerzeichen: Sonst koennte eingefuegter Text den Einfuegemodus beenden und Befehle ausloesen. */
    static String sanitizePaste(String text) {
        return text.replace("\r\n", "\r").replace('\n', '\r')
                .replaceAll("[\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f\\x7f-\\x9f]", "");
    }

    /** Sucht in Verlauf und Bildschirm und springt zum letzten Treffer. Liefert die Trefferzahl. */
    public int search(String query) {
        searched = query;
        matches = find(query);
        currentMatch = -1;
        if (!matches.isEmpty()) showMatch(matches.size() - 1);
        requestPaint();
        return matches.size();
    }

    private List<Match> find(String query) {
        List<Match> found = new ArrayList<>();
        if (session == null || query.isEmpty()) return found;
        String q = Texts.lower(query);
        TerminalTextBuffer buffer = session.buffer();
        buffer.lock();
        try {
            long end = base() + buffer.getHeight();
            long row = base() - buffer.getHistoryLinesCount();
            while (row < end) {
                LogicalLine line = logicalLine(row);
                String text = Texts.lower(line.text);
                for (int at = text.indexOf(q); at >= 0; at = text.indexOf(q, at + q.length())) {
                    Cell last = line.cell(at + q.length() - 1);
                    found.add(new Match(line.cell(at), new Cell(last.row, last.col + 1)));
                }
                while (wrapsIntoNext(row)) row++;
                row++;
            }
        } finally {
            buffer.unlock();
        }
        return found;
    }

    /** Naechster (+1) oder vorheriger (-1) Treffer. Liefert dessen Nummer ab 1, 0 ohne Treffer. */
    public int stepMatch(int step) {
        if (matches.isEmpty()) return 0;
        showMatch(Math.floorMod(currentMatch + step, matches.size()));
        return currentMatch + 1;
    }

    private void showMatch(int i) {
        currentMatch = i;
        long index = matches.get(i).from.row - base();
        boolean visible = index + scrollOffset >= 0 && index + scrollOffset < rows;
        if (!visible) setScrollOffset((int) Math.max(0, rows / 2 - index));
        requestPaint();
    }

    // ---------------------------------------------------------------- Tastatur

    private void onKeyPressed(KeyEvent e) {
        if (session == null) return;
        KeyCode code = e.getCode();
        // AltGr kommt als Strg+Alt an (@, {, [ auf deutschen Tastaturen): das erledigt KEY_TYPED.
        boolean altGr = e.isControlDown() && e.isAltDown();
        boolean ctrl = e.isControlDown() && !altGr;
        boolean alt = e.isAltDown() && !altGr;
        boolean shift = e.isShiftDown();

        if (ctrl && code == KeyCode.C && (hasSelection() || shift)) {
            copySelection();
            clearSelection();
            e.consume();
            return;
        }
        if (ctrl && code == KeyCode.V || shift && code == KeyCode.INSERT) {
            paste();
            e.consume();
            return;
        }
        if (shift && (code == KeyCode.PAGE_UP || code == KeyCode.PAGE_DOWN)) {
            setScrollOffset(scrollOffset + (code == KeyCode.PAGE_UP ? rows - 1 : 1 - rows));
            e.consume();
            return;
        }

        if (code == KeyCode.ESCAPE && layer.selected() != null) {
            select(null);
            setScrollOffset(0);
            e.consume();
            return;
        }

        byte[] bytes = KeyEncoder.encode(code, ctrl, alt, shift);
        if (bytes == null && !altGr && !code.isLetterKey() && !code.isDigitKey() && !code.isModifierKey()) {
            int mods = (shift ? InputEvent.SHIFT_DOWN_MASK : 0)
                    | (ctrl ? InputEvent.CTRL_DOWN_MASK : 0) | (alt ? InputEvent.ALT_DOWN_MASK : 0);
            bytes = session.terminal().getCodeForKey(code.getCode(), mods);
        }
        if (bytes == null) return;
        e.consume();
        userInput();
        if (bytes.length == 1 && bytes[0] == '\r') session.send("\r");
        else session.send(bytes);
    }

    private void onKeyTyped(KeyEvent e) {
        if (session == null) return;
        boolean altGr = e.isControlDown() && e.isAltDown();
        if ((e.isControlDown() || e.isAltDown()) && !altGr) return;
        String s = e.getCharacter();
        if (s.isEmpty() || s.equals(KeyEvent.CHAR_UNDEFINED) || s.charAt(0) < ' ' || s.charAt(0) == 127) return;
        e.consume();
        type(s);
    }

    private void type(String s) {
        userInput();
        session.send(s);
    }

    private void userInput() {
        setScrollOffset(0);
        select(null);
        if (hasSelection()) clearSelection();
    }

    // ---------------------------------------------------------------- Zugriff

    public TerminalSession session() { return session; }
    public ReadOnlyStringProperty titleProperty() { return title.getReadOnlyProperty(); }
    /** Bekommt das angeklickte Wort und seine ganze Zeile. */
    public void setOnLink(BiConsumer<String, String> handler) { onLink = handler; }
    public void setConfirmPaste(Predicate<String> handler) { confirmPaste = handler; }
    public void setOnBell(Runnable handler) { onBell = handler; }
    public void setOnMenu(Consumer<MouseEvent> handler) { onMenu = handler; }

    /** Rueckrufe des Emulators. Laufen auf dessen Thread. */
    private final class Display implements TerminalDisplay {
        volatile boolean cursorVisible = true;
        volatile CursorStyle shape;
        volatile MouseMode mouseMode = MouseMode.MOUSE_REPORTING_NONE;
        volatile boolean bracketedPaste;
        private volatile String windowTitle = "";

        @Override
        public void setCursor(int x, int y) {
            requestPaint();
        }

        @Override
        public void setCursorShape(CursorShape s) {
            shape = s == null ? null : switch (s) {
                case BLINK_BLOCK, STEADY_BLOCK -> CursorStyle.BLOCK;
                case BLINK_UNDERLINE, STEADY_UNDERLINE -> CursorStyle.UNDERLINE;
                case BLINK_VERTICAL_BAR, STEADY_VERTICAL_BAR -> CursorStyle.BAR;
            };
            requestPaint();
        }

        @Override
        public void beep() {
            Platform.runLater(onBell);
        }

        @Override
        public void scrollArea(int top, int size, int dy) {
            requestPaint();
        }

        @Override
        public void setCursorVisible(boolean visible) {
            cursorVisible = visible;
            requestPaint();
        }

        @Override
        public void useAlternateScreenBuffer(boolean use) {
            Platform.runLater(() -> {
                scrollOffset = 0;
                matches = List.of();
                clearSelection();
            });
        }

        @Override
        public String getWindowTitle() {
            return windowTitle;
        }

        @Override
        public void setWindowTitle(String t) {
            windowTitle = t;
            Platform.runLater(() -> title.set(t));
        }

        @Override
        public TerminalSelection getSelection() {
            return null;
        }

        @Override
        public void terminalMouseModeSet(MouseMode mode) {
            mouseMode = mode;
        }

        @Override
        public void setMouseFormat(MouseFormat format) {
            // JediTerminal kodiert Mausereignisse selbst
        }

        @Override
        public boolean ambiguousCharsAreDoubleWidth() {
            return false;
        }

        @Override
        public void setBracketedPasteMode(boolean enabled) {
            bracketedPaste = enabled;
        }

        @Override
        public com.jediterm.core.Color getWindowForeground() {
            return toJediTerm(painter.foreground());
        }

        @Override
        public com.jediterm.core.Color getWindowBackground() {
            return toJediTerm(painter.background());
        }

        private com.jediterm.core.Color toJediTerm(Color c) {
            return new com.jediterm.core.Color(
                    (int) (c.getRed() * 255), (int) (c.getGreen() * 255), (int) (c.getBlue() * 255));
        }
    }
}
