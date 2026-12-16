package dev.nox.terminal;

import com.jediterm.core.input.InputEvent;
import com.jediterm.core.input.MouseEvent.Type;
import com.jediterm.core.input.MouseWheelEvent;
import com.jediterm.core.util.TermSize;
import com.jediterm.terminal.CursorShape;
import com.jediterm.terminal.TerminalColor;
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
import dev.nox.core.Settings;
import dev.nox.core.Settings.CursorStyle;
import dev.nox.theme.Theme;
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
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.ScrollBar;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.FontPosture;
import javafx.scene.text.FontSmoothingType;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Zeichnet den Textpuffer einer {@link TerminalSession} auf ein Canvas und leitet Tastatur und Maus weiter.
 *
 * <p>Zeilen werden durchgehend gezaehlt ("absolute Zeile"), damit Auswahl und Suchtreffer stehen
 * bleiben, waehrend unten neue Ausgabe dazukommt. Gezeichnet wird nur bei Aenderungen.
 */
public final class TerminalView extends Region {
    private static final double PAD = 10;
    private static final double MIN_FRAME_MS = 12;

    /** Treffer der Suche; kann ueber einen Zeilenumbruch gehen. */
    private record Match(Cell from, Cell to) {}

    /** Eine Ausgabezeile, auch wenn sie am Fensterrand auf mehrere Bildschirmzeilen umbricht. */
    private record LogicalLine(long firstRow, int width, String text) {
        Cell cell(int offset) {
            return new Cell(firstRow + offset / width, offset % width);
        }
    }

    private record Cell(long row, int col) implements Comparable<Cell> {
        @Override
        public int compareTo(Cell o) {
            return row != o.row ? Long.compare(row, o.row) : Integer.compare(col, o.col);
        }
    }

    private final Canvas canvas = new Canvas();
    private final Rectangle cursorNode = new Rectangle();
    private final ScrollBar scrollBar = new ScrollBar();
    private final Display display = new Display();
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper("");

    private TerminalSession session;
    private Theme theme;
    private Settings settings;

    // Schriftmasse
    private Font regular;
    private Font bold;
    private Font italic;
    private Font boldItalic;
    private double cellW = 8;
    private double cellH = 16;
    private double ascent = 12;
    private int cols;
    private int rows;

    // Farben
    private Color fg = Color.WHITE;
    private Color bg = Color.BLACK;
    private Color selectionColor = Color.GRAY;
    private final Color[] ansi = new Color[16];
    private final Map<Integer, Color> rgbCache = new HashMap<>();

    // Ansicht
    private int scrollOffset;
    private long lastBase;
    private volatile long discarded;
    private Cell selAnchor;
    private Cell selHead;
    private int clickCount;
    private boolean selecting;
    private List<Match> matches = List.of();
    private int currentMatch = -1;
    private boolean updatingScrollBar;
    private double cursorX;
    private double cursorY;

    private final AtomicBoolean paintQueued = new AtomicBoolean();
    private long lastPaint;
    private final PauseTransition resizeDelay = new PauseTransition(Duration.millis(60));
    private final Timeline blink = new Timeline();
    private Timeline glide;

    private Consumer<String> onLink = s -> {};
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
        getChildren().addAll(canvas, cursorNode, scrollBar);
        setCursor(Cursor.TEXT);

        apply(settings, theme);
        resizeDelay.setOnFinished(e -> sendResize());
        focusedProperty().addListener((o, a, focused) -> restartBlink());
        sceneProperty().addListener((o, a, scene) -> {
            restartBlink();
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
        addEventHandler(ScrollEvent.SCROLL, this::onScroll);
        setOnInputMethodTextChanged(e -> {
            if (session != null && !e.getCommitted().isEmpty()) type(e.getCommitted());
        });
    }

    // ---------------------------------------------------------------- Aufbau

    /** Einstellungen und Farben uebernehmen; auch waehrend die Session laeuft. */
    public void apply(Settings s, Theme t) {
        settings = s;
        theme = t;
        fg = Color.web(t.text());
        bg = Color.web(t.bg());
        selectionColor = Color.web(t.selection());
        for (int i = 0; i < 16; i++) ansi[i] = Color.web(t.ansi().get(i));

        String family = s.terminal.fontFamily;
        double size = s.terminal.fontSize;
        regular = Font.font(family, size);
        bold = Font.font(family, FontWeight.BOLD, size);
        italic = Font.font(family, FontPosture.ITALIC, size);
        boldItalic = Font.font(family, FontWeight.BOLD, FontPosture.ITALIC, size);
        Text probe = new Text("M".repeat(100));
        probe.setFont(regular);
        cellW = probe.getLayoutBounds().getWidth() / 100;
        double natural = probe.getLayoutBounds().getHeight();
        cellH = Math.max(1, Math.round(natural * s.terminal.lineHeight));
        ascent = Math.round(probe.getBaselineOffset() + (cellH - natural) / 2);
        cursorNode.setFill(Color.web(t.cursor()));
        restartBlink();
        requestLayout();
        requestPaint();
    }

    /** Startet die Shell. Erst aufrufen, wenn das Element eine Groesse hat. */
    public TerminalSession open(ShellProfile profile, Path dir) throws IOException {
        computeGrid();
        session = new TerminalSession(profile, dir, new TermSize(cols, rows), settings.terminal.scrollback, display);
        TerminalTextBuffer buffer = session.buffer();
        buffer.addModelListener(this::requestPaint);
        buffer.addChangesListener(new TextBufferChangesListener() {
            @Override
            public void linesDiscardedFromHistory(List<TerminalLine> lines) {
                discarded += lines.size(); // laeuft immer unter der Puffersperre
            }
        });
        lastBase = base();
        return session;
    }

    private void computeGrid() {
        cols = Math.max(10, (int) ((getWidth() - 2 * PAD) / cellW));
        rows = Math.max(3, (int) ((getHeight() - 2 * PAD) / cellH));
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
        g.setFill(bg);
        g.fillRect(0, 0, canvas.getWidth(), canvas.getHeight());
        if (session == null) return;

        TerminalTextBuffer buffer = session.buffer();
        g.setFontSmoothingType(FontSmoothingType.LCD);
        buffer.lock();
        try {
            followHistory(buffer);
            int visible = Math.min(rows, buffer.getHeight());
            long base = base();
            for (int row = 0; row < visible; row++) {
                int index = row - scrollOffset;
                paintLine(g, buffer.getLine(index), row, base + index);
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

    private double snap(double v) {
        double scale = getScene() == null || getScene().getWindow() == null
                ? 1 : getScene().getWindow().getOutputScaleX();
        return Math.round(v * scale) / scale;
    }

    private double colX(int col) {
        return snap(PAD + col * cellW);
    }

    private void paintLine(GraphicsContext g, TerminalLine line, int row, long absRow) {
        double y = PAD + row * cellH;
        int[] x = {0};
        line.forEachEntry(entry -> {
            int len = entry.getLength();
            Color back = background(entry.getStyle());
            if (back != null) {
                g.setFill(back);
                g.fillRect(colX(x[0]), y, colX(x[0] + len) - colX(x[0]), cellH);
            }
            x[0] += len;
        });
        paintMarks(g, absRow, y);
        x[0] = 0;
        line.forEachEntry(entry -> {
            if (!entry.isNul() && !entry.getStyle().hasOption(TextStyle.Option.HIDDEN)) {
                paintText(g, entry.getText().toString(), entry.getStyle(), x[0], y);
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
        g.setFill(selectionColor);
        fillRange(g, selectionStart(), selectionEnd(), absRow, y);
    }

    private void fillRange(GraphicsContext g, Cell a, Cell b, long absRow, double y) {
        if (absRow < a.row || absRow > b.row) return;
        int from = absRow == a.row ? a.col : 0;
        int to = absRow == b.row ? b.col : cols;
        g.fillRect(colX(from), y, colX(to) - colX(from), cellH);
    }

    private void paintText(GraphicsContext g, String text, TextStyle style, int col, double y) {
        Color color = foreground(style);
        boolean isBold = style.hasOption(TextStyle.Option.BOLD);
        boolean isItalic = style.hasOption(TextStyle.Option.ITALIC);
        g.setFill(color);
        g.setStroke(color);
        g.setFont(isBold ? (isItalic ? boldItalic : bold) : isItalic ? italic : regular);
        double baseline = y + ascent;

        // ASCII am Stueck zeichnen; alles andere einzeln an seine Zelle, weil Ersatzschriften andere Breiten haben.
        int i = 0;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (c >= ' ' && c < 0x7f) {
                int start = i;
                while (i < n && text.charAt(i) >= ' ' && text.charAt(i) < 0x7f) i++;
                String run = text.substring(start, i);
                if (!run.isBlank()) g.fillText(run, PAD + (col + start) * cellW, baseline);
                continue;
            }
            if (c != CharUtils.DWC && c != CharUtils.NUL_CHAR && c != 0xa0) {
                if (GlyphPainter.handles(c)) {
                    GlyphPainter.paint(g, c, colX(col + i), y, colX(col + i + 1), y + cellH);
                } else {
                    boolean pair = Character.isHighSurrogate(c) && i + 1 < n
                            && Character.isLowSurrogate(text.charAt(i + 1));
                    g.fillText(text.substring(i, i + (pair ? 2 : 1)), PAD + (col + i) * cellW, baseline);
                    if (pair) i++;
                }
            }
            i++;
        }
        if (style.hasOption(TextStyle.Option.UNDERLINED)) {
            double uy = Math.min(baseline + 2, y + cellH - 1);
            g.fillRect(colX(col), uy, colX(col + n) - colX(col), 1);
        }
    }

    private Color foreground(TextStyle style) {
        Color c = style.hasOption(TextStyle.Option.INVERSE)
                ? resolve(style.getBackground(), bg) : resolve(style.getForeground(), fg);
        return style.hasOption(TextStyle.Option.DIM) ? c.deriveColor(0, 1, 1, 0.6) : c;
    }

    private Color background(TextStyle style) {
        if (style.hasOption(TextStyle.Option.INVERSE)) return resolve(style.getForeground(), fg);
        return style.getBackground() == null ? null : resolve(style.getBackground(), bg);
    }

    private Color resolve(TerminalColor c, Color fallback) {
        if (c == null) return fallback;
        if (c.isIndexed()) return ansi[c.getColorIndex() & 15];
        com.jediterm.core.Color rgb = c.toColor();
        return rgbCache.computeIfAbsent(rgb.getRGB(), k -> Color.rgb(rgb.getRed(), rgb.getGreen(), rgb.getBlue()));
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
        cursorNode.setWidth(style == CursorStyle.BAR ? 2 : cellW);
        cursorNode.setHeight(style == CursorStyle.UNDERLINE ? 2 : cellH);
        double x = colX(col);
        double y = PAD + row * cellH + (style == CursorStyle.UNDERLINE ? cellH - 2 : 0);
        if (x == cursorX && y == cursorY && wasVisible) return;
        boolean sameRow = y == cursorY;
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
        blink.stop();
        double on = cursorStyle() == CursorStyle.BLOCK ? 0.55 : 1;
        cursorNode.setOpacity(isFocused() ? on : 0.3);
        if (!isFocused() || !settings.terminal.cursorBlink || getScene() == null) return;
        blink.getKeyFrames().setAll(
                new KeyFrame(Duration.ZERO, new KeyValue(cursorNode.opacityProperty(), on)),
                new KeyFrame(Duration.millis(550), new KeyValue(cursorNode.opacityProperty(), on)),
                new KeyFrame(Duration.millis(650), new KeyValue(cursorNode.opacityProperty(), 0)),
                new KeyFrame(Duration.millis(1050), new KeyValue(cursorNode.opacityProperty(), 0)),
                new KeyFrame(Duration.millis(1150), new KeyValue(cursorNode.opacityProperty(), on)));
        blink.setCycleCount(Animation.INDEFINITE);
        blink.play();
    }

    // ---------------------------------------------------------------- Scrollen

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
        int col = (int) Math.max(0, Math.min(cols, Math.round((x - PAD) / cellW)));
        int row = (int) Math.max(0, Math.min(rows - 1, Math.floor((y - PAD) / cellH)));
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
                cellAt(e.getX() - cellW / 2, e.getY()));
    }

    private void onMousePressed(MouseEvent e) {
        requestFocus();
        if (session == null || e.getX() >= scrollBar.getLayoutX() && scrollBar.isVisible()) return;
        if (e.getButton() == MouseButton.PRIMARY && e.isControlDown()) {
            String link = tokenAt(e.getX(), e.getY());
            if (link != null) onLink.accept(link);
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
                if (clickCount == 2) selectWord(cellAt(e.getX() - cellW / 2, e.getY()));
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
        if (e.getY() < 0) setScrollOffset(scrollOffset + 1);
        if (e.getY() > getHeight()) setScrollOffset(scrollOffset - 1);
        selHead = cellAt(e.getX(), e.getY());
        requestPaint();
    }

    private void onMouseReleased(MouseEvent e) {
        if (session == null) return;
        if (selecting) {
            selecting = false;
            if (settings.terminal.copyOnSelect && hasSelection()) copySelection();
        } else if (reportsMouse(e)) {
            report(Type.RELEASED, e);
        }
    }

    private void onMouseMoved(MouseEvent e) {
        setCursor(e.isControlDown() && tokenAt(e.getX(), e.getY()) != null ? Cursor.HAND : Cursor.TEXT);
        if (session != null && reportsMouse(e)) report(Type.MOVED, e);
    }

    /** Das zusammenhaengende Wort unter der Maus, z. B. eine URL oder ein Dateipfad. */
    private String tokenAt(double x, double y) {
        if (session == null) return null;
        Cell c = cellAt(x - cellW / 2, y);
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
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    public void paste() {
        String text = Clipboard.getSystemClipboard().getString();
        if (text != null) paste(text);
    }

    public void paste(String text) {
        if (session == null || text.isEmpty()) return;
        String clean = sanitizePaste(text);
        boolean multiline = clean.stripTrailing().indexOf('\r') >= 0;
        if (multiline && !display.bracketedPaste && settings.terminal.warnOnMultilinePaste
                && !confirmPaste.test(text)) return;
        setScrollOffset(0);
        if (display.bracketedPaste) {
            session.send(("\u001b[200~" + clean + "\u001b[201~").getBytes(StandardCharsets.UTF_8));
        } else {
            session.send(clean);
        }
    }

    /** Ohne Steuerzeichen: Sonst koennte eingefuegter Text den Einfuegemodus beenden und Befehle ausloesen. */
    static String sanitizePaste(String text) {
        return text.replace("\r\n", "\r").replace('\n', '\r')
                .replaceAll("[\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f\\x7f-\\x9f]", "");
    }

    /** Sucht in Verlauf und Bildschirm und springt zum letzten Treffer. Liefert die Trefferzahl. */
    public int search(String query) {
        matches = List.of();
        currentMatch = -1;
        if (session != null && !query.isEmpty()) {
            List<Match> found = new ArrayList<>();
            String q = query.toLowerCase();
            TerminalTextBuffer buffer = session.buffer();
            buffer.lock();
            try {
                long end = base() + buffer.getHeight();
                long row = base() - buffer.getHistoryLinesCount();
                while (row < end) {
                    LogicalLine line = logicalLine(row);
                    String text = line.text.toLowerCase();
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
            matches = found;
            if (!found.isEmpty()) showMatch(found.size() - 1);
        }
        requestPaint();
        return matches.size();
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

        byte[] bytes = encode(code, ctrl, alt, shift);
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

    /** Tasten, die JediTerm nicht oder anders kodiert. Null = nicht zustaendig. */
    static byte[] encode(KeyCode code, boolean ctrl, boolean alt, boolean shift) {
        switch (code) {
            case ENTER:
                return alt ? new byte[]{27, '\r'} : new byte[]{'\r'};
            case ESCAPE:
                return new byte[]{27};
            case TAB:
                return ctrl ? null : shift ? new byte[]{27, '[', 'Z'} : new byte[]{'\t'};
            case BACK_SPACE:
                return ctrl ? new byte[]{8} : alt ? new byte[]{27, 127} : new byte[]{127};
            case SPACE:
                return ctrl ? new byte[]{0} : null;
            default:
                break;
        }
        if (code.isLetterKey()) {
            char c = code.getChar().charAt(0);
            if (ctrl && !shift) return new byte[]{(byte) (c & 0x1f)};
            if (alt) return new byte[]{27, (byte) (shift ? c : Character.toLowerCase(c))};
        }
        if (alt && code.isDigitKey() && !code.isKeypadKey()) return new byte[]{27, (byte) code.getChar().charAt(0)};
        return null;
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
        if (hasSelection()) clearSelection();
    }

    // ---------------------------------------------------------------- Zugriff

    public TerminalSession session() { return session; }
    public ReadOnlyStringProperty titleProperty() { return title.getReadOnlyProperty(); }
    public void setOnLink(Consumer<String> handler) { onLink = handler; }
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
            return toJediTerm(fg);
        }

        @Override
        public com.jediterm.core.Color getWindowBackground() {
            return toJediTerm(bg);
        }

        private com.jediterm.core.Color toJediTerm(Color c) {
            return new com.jediterm.core.Color(
                    (int) (c.getRed() * 255), (int) (c.getGreen() * 255), (int) (c.getBlue() * 255));
        }
    }
}
