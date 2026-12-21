package dev.gimbal.media;

import dev.gimbal.core.Async;
import dev.gimbal.theme.Theme;
import dev.gimbal.theme.ThemeManager;
import dev.gimbal.ui.Ui;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.List;

/**
 * Die Wellenform mit Auswahl und Abspielstelle. Ziehen waehlt aus, ein Klick setzt die Stelle, das Mausrad zoomt auf
 * die Maus, mit Umschalt verschiebt es. Alle Stellen zaehlen im Schnitt.
 */
final class WaveView extends Region {
    /** Was die Zeitleiste zeigt. Stellen sind Abtastwerte beim Ton, Millisekunden beim Video. */
    interface Model {
        long length();

        /** Stellen, an denen etwas herausgeschnitten wurde. */
        List<Long> joints();

        default List<Long> splits() {
            return List.of();
        }

        /** Balken ueber der Wellenform, etwa Texte; sie lassen sich ziehen. */
        default List<Bar> bars() {
            return List.of();
        }

        /** Der Nutzer hat einen Balken verschoben oder an einem Ende gezogen. @param amend gehoert noch zur vorigen Aenderung */
        default void move(int bar, long from, long to, boolean amend) {}

        /** Der Nutzer hat einen Balken angeklickt. */
        default void pick(int bar) {}

        /** So viele Einheiten sind eine Sekunde. */
        double second();

        /** Der jetzige Stand zum Messen im Hintergrund. */
        Peaks peaks();

        /** Vorschaubilder nebeneinander in einem Bild; null = keine. */
        default Image pictures() {
            return null;
        }

        /** Der Ausschnitt aus {@link #pictures} fuer diese Stelle. */
        default Rectangle2D picture(long position) {
            return Rectangle2D.EMPTY;
        }
    }

    /** Ein Stueck auf einer eigenen Spur, Stellen im Schnitt. */
    record Bar(String name, long from, long to, boolean selected) {}

    @FunctionalInterface
    interface Peaks {
        float[] of(long from, long length, int width);
    }

    /** So weit darf die Maus beim Klicken wackeln. */
    private static final double CLICK = 3;
    /** Weniger Werte zeigt auch der staerkste Zoom nicht. */
    private static final long CLOSEST = 200;
    /** So viele Werte je Bildpunkt sieht sich {@link #peaks} hoechstens an. */
    private static final int SAMPLES = 512;

    private static final double RULER = 20;
    private static final double BAR = 24;
    /** So nah am Ende eines Balkens zieht man das Ende statt des Balkens. */
    private static final double EDGE = 7;
    private static final double[] TICKS = {0.1, 0.5, 1, 2, 5, 10, 30, 60, 300, 600, 1800, 3600};

    private enum Part { START, END, ALL }

    private final Canvas canvas = new Canvas();
    private final Model edit;
    private final ThemeManager themes;
    private final Runnable moved;
    private long viewFrom;
    private long viewLength;
    private long cursor;
    private long anchor;
    private long selectionFrom;
    private long selectionTo;
    private double pressedAt;
    /** Ausschlaege je Bildpunkt, im Hintergrund berechnet. */
    private float[] peaks = {};
    private long asked;
    /** Der Balken unter der gedrueckten Maus, -1 = keiner. */
    private int bar = -1;
    private Part part;
    private Bar grabbed;
    private boolean barMoved;
    private double mouse = -1;

    /** @param moved der Nutzer hat eine andere Stelle oder Auswahl gewaehlt */
    WaveView(Model edit, ThemeManager themes, Runnable moved) {
        this.edit = edit;
        this.themes = themes;
        this.moved = moved;
        viewLength = edit.length();
        getStyleClass().add("wave-view");
        getChildren().add(canvas);
        setMinSize(0, 0);
        setFocusTraversable(true);
        setOnMousePressed(this::pressed);
        setOnMouseDragged(this::dragged);
        setOnScroll(this::scrolled);
        setOnMouseMoved(e -> {
            mouse = e.getX();
            int at = barAt(e.getX(), e.getY());
            setCursor(at < 0 ? Cursor.DEFAULT : partAt(edit.bars().get(at), e.getX()) == Part.ALL ? Cursor.OPEN_HAND : Cursor.H_RESIZE);
            draw();
        });
        setOnMouseExited(e -> {
            mouse = -1;
            draw();
        });
        Ui.whileShown(this, () -> {
            ChangeListener<Theme> redraw = (o, a, b) -> draw();
            themes.currentProperty().addListener(redraw);
            return () -> themes.currentProperty().removeListener(redraw);
        });
    }

    @Override
    protected void layoutChildren() {
        if (canvas.getWidth() == getWidth() && canvas.getHeight() == getHeight()) return;
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        measure();
    }

    // ---------------------------------------------------------------- Stellen

    long cursor() {
        return cursor;
    }

    void setCursor(long position) {
        cursor = inside(position);
        draw();
    }

    boolean hasSelection() {
        return selectionTo > selectionFrom;
    }

    long selectionFrom() {
        return selectionFrom;
    }

    long selectionTo() {
        return selectionTo;
    }

    void select(long from, long to) {
        selectionFrom = inside(Math.min(from, to));
        selectionTo = inside(Math.max(from, to));
        draw();
        moved.run();
    }

    /** Die Auswahl beginnt an der Abspielstelle. */
    void selectFromCursor() {
        select(cursor, selectionTo > cursor ? selectionTo : edit.length());
    }

    /** Die Auswahl endet an der Abspielstelle. */
    void selectToCursor() {
        select(selectionFrom < cursor ? selectionFrom : 0, cursor);
    }

    /** Balken sind anders, die Aufnahme nicht. */
    void redraw() {
        draw();
    }

    /** Bilder oder Ton sind inzwischen geladen. */
    void repaint() {
        measure();
    }

    private long inside(long position) {
        return Math.max(0, Math.min(edit.length(), position));
    }

    private double x(long position) {
        return (position - viewFrom) * getWidth() / Math.max(1, viewLength);
    }

    private long position(double x) {
        return inside(viewFrom + Math.round(x * viewLength / Math.max(1, getWidth())));
    }

    private void pressed(MouseEvent e) {
        requestFocus();
        pressedAt = e.getX();
        bar = barAt(e.getX(), e.getY());
        if (bar >= 0) {
            grabbed = edit.bars().get(bar);
            part = partAt(grabbed, e.getX());
            barMoved = false;
            edit.pick(bar);
            draw();
            return;
        }
        long at = position(e.getX());
        if (e.isShiftDown()) {
            // Die Auswahl waechst vom entfernteren Ende aus, ohne Auswahl von der Abspielstelle
            anchor = !hasSelection() ? cursor : Math.abs(at - selectionFrom) < Math.abs(at - selectionTo) ? selectionTo : selectionFrom;
            select(anchor, at);
            return;
        }
        anchor = at;
        cursor = at;
        select(at, at);
    }

    private int barAt(double x, double y) {
        List<Bar> bars = edit.bars();
        double top = barsTop();
        if (y < top || y > top + BAR) return -1;
        for (int i = bars.size() - 1; i >= 0; i--) if (x >= x(bars.get(i).from()) - 2 && x <= x(bars.get(i).to()) + 2) return i;
        return -1;
    }

    private Part partAt(Bar b, double x) {
        if (x(b.to()) - x(b.from()) < 3 * EDGE) return Part.ALL;
        return x < x(b.from()) + EDGE ? Part.START : x > x(b.to()) - EDGE ? Part.END : Part.ALL;
    }

    private void dragBar(double x) {
        long by = Math.round((x - pressedAt) * viewLength / Math.max(1, getWidth()));
        if (by == 0 && !barMoved) return;
        long least = Math.round(edit.second() / 5);
        long from = part == Part.END ? grabbed.from() : grabbed.from() + by;
        long to = part == Part.START ? grabbed.to() : grabbed.to() + by;
        if (part == Part.START) from = Math.min(from, to - least);
        if (part == Part.END) to = Math.max(to, from + least);
        if (part == Part.ALL) {
            long inside = Math.max(0, from) - from + Math.min(edit.length(), to) - to;
            from += inside;
            to += inside;
        }
        edit.move(bar, inside(from), inside(to), barMoved);
        barMoved = true;
        draw();
    }

    private void dragged(MouseEvent e) {
        if (bar >= 0) {
            dragBar(e.getX());
            return;
        }
        if (!hasSelection() && Math.abs(e.getX() - pressedAt) < CLICK) return;
        select(anchor, position(e.getX()));
        setCursor(selectionFrom);
        moved.run();
    }

    private void scrolled(ScrollEvent e) {
        // Mit Umschalt meldet JavaFX das Mausrad waagrecht
        boolean sideways = e.isShiftDown() || e.getDeltaY() == 0;
        double delta = e.getDeltaY() == 0 ? e.getDeltaX() : e.getDeltaY();
        if (delta == 0) return;
        e.consume();
        if (sideways) {
            viewFrom -= Math.round(Math.signum(delta) * viewLength / 10.0);
        } else {
            long under = position(e.getX());
            viewLength = Math.round(viewLength * (delta > 0 ? 0.8 : 1.25));
            fitView();
            viewFrom = under - Math.round(e.getX() / Math.max(1, getWidth()) * viewLength);
        }
        fitView();
        measure();
    }

    private void fitView() {
        long all = edit.length();
        viewLength = Math.max(Math.min(CLOSEST, all), Math.min(all, viewLength));
        viewFrom = Math.max(0, Math.min(all - viewLength, viewFrom));
    }

    /** Beim Abspielen: Laeuft die Stelle aus dem Bild, blaettert die Ansicht mit. */
    void follow(long position) {
        cursor = inside(position);
        if (cursor < viewFrom || cursor > viewFrom + viewLength) {
            viewFrom = cursor;
            fitView();
            measure();
        } else {
            draw();
        }
    }

    // ---------------------------------------------------------------- Zeichnen

    /** Die Aufnahme ist anders. Nach einem Schnitt gilt die alte Auswahl nicht mehr, und alles ist wieder zu sehen. */
    void changed(boolean lengthChanged) {
        if (lengthChanged) {
            selectionFrom = 0;
            selectionTo = 0;
            viewLength = edit.length();
        }
        cursor = inside(cursor);
        fitView();
        measure();
    }

    private void measure() {
        draw();
        int width = (int) getWidth();
        if (width <= 0) return;
        long run = ++asked;
        Peaks now = edit.peaks();
        long from = viewFrom;
        long length = viewLength;
        Async.run(() -> now.of(from, length, width), found -> {
            if (run != asked) return;
            peaks = found;
            draw();
        });
    }

    /** Groesster Ausschlag je Bildpunkt. Bei langen Aufnahmen genuegt eine Stichprobe, sonst dauerte jeder Zoom Sekunden. */
    static float[] peaks(Take take, long from, long length, int width) {
        float[] out = new float[width];
        double[] frame = new double[take.channels()];
        for (int x = 0; x < width; x++) {
            long a = from + length * x / width;
            long b = Math.min(take.length(), Math.max(a + 1, from + length * (x + 1) / width));
            long step = Math.max(1, (b - a) / SAMPLES);
            double max = 0;
            for (long i = a; i < b; i += step) {
                take.frame(i, frame);
                for (double v : frame) max = Math.max(max, Math.abs(v));
            }
            out[x] = (float) max;
        }
        return out;
    }

    private void draw() {
        double h = getHeight();
        Theme t = themes.current();
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.clearRect(0, 0, getWidth(), h);
        double top = ruler(g, t) + drawPictures(g) + drawBars(g, t);
        if (hasSelection()) {
            g.setFill(Color.web(t.accent(), 0.22));
            g.fillRect(x(selectionFrom), 0, Math.max(1, x(selectionTo) - x(selectionFrom)), h);
        }
        Color normal = Color.web(t.accent());
        Color tooLoud = Color.web(t.ansi().get(1));
        // Schmale Saeulen mit Luecken; was schon gespielt ist, leuchtet, der Rest wartet blasser
        double now = x(cursor);
        for (int i = 0; i + 2 < peaks.length; i += 4) {
            float loud = Math.max(peaks[i], Math.max(peaks[i + 1], peaks[i + 2]));
            double size = Math.max(2, Math.min(1, loud) * (h - top) * 0.88);
            Color c = loud > 1 ? tooLoud : normal;
            g.setFill(i <= now ? c : c.deriveColor(0, 0.8, 0.85, 0.55));
            g.fillRoundRect(i, top + (h - top - size) / 2, 3, size, 3, 3);
        }
        g.setStroke(Color.web(t.text(), 0.35));
        g.setLineDashes(3, 3);
        for (long joint : edit.joints()) line(g, joint, h);
        g.setLineDashes();
        g.setStroke(Color.web(t.ansi().get(3)));
        for (long split : edit.splits()) line(g, split, h);
        if (mouse >= 0) {
            g.setStroke(Color.web(t.text(), 0.25));
            g.strokeLine(Math.round(mouse) + 0.5, RULER, Math.round(mouse) + 0.5, h);
        }
        g.setStroke(Color.web(t.text()));
        line(g, cursor, h);
        double x = Math.round(now) + 0.5;
        g.setFill(Color.web(t.text()));
        g.fillPolygon(new double[]{x - 6, x + 6, x + 6, x, x - 6}, new double[]{2, 2, 10, 17, 10}, 5);
    }

    /** Zeitmarken in runden Abstaenden, passend zum Zoom. @return Hoehe */
    private double ruler(GraphicsContext g, Theme t) {
        double perSecond = edit.second() * getWidth() / Math.max(1, viewLength);
        double step = TICKS[TICKS.length - 1];
        for (int i = TICKS.length - 1; i >= 0; i--) if (TICKS[i] * perSecond >= 70) step = TICKS[i];
        g.setFill(Color.web(t.muted()));
        g.setStroke(Color.web(t.muted(), 0.4));
        g.setFont(Font.font(11));
        double first = Math.floor(viewFrom / edit.second() / step) * step;
        for (double s = first; x(Math.round(s * edit.second())) < getWidth(); s += step) {
            double x = Math.round(x(Math.round(s * edit.second()))) + 0.5;
            g.strokeLine(x, RULER - 7, x, RULER);
            if (x >= 0) g.fillText(step < 1 ? AudioEditor.clock(s) : String.format("%d:%02d", (long) s / 60, (long) s % 60), x + 4, 13);
        }
        return RULER;
    }

    private double barsTop() {
        return RULER + pictureHeight();
    }

    /** @return Hoehe der Spur, 0 = es gibt keine Balken */
    private double drawBars(GraphicsContext g, Theme t) {
        List<Bar> bars = edit.bars();
        if (bars.isEmpty()) return 0;
        double top = barsTop();
        g.setFont(Font.font(12));
        for (Bar b : bars) {
            double from = x(b.from());
            double width = Math.max(6, x(b.to()) - from);
            g.setFill(Color.web(t.ansi().get(5), b.selected() ? 0.95 : 0.6));
            g.fillRoundRect(from, top + 3, width, BAR - 6, 6, 6);
            g.save();
            g.beginPath();
            g.rect(from + 4, top, width - 8, BAR);
            g.clip();
            g.setFill(Color.gray(0.05));
            g.fillText(b.name(), from + 9, top + 16);
            g.restore();
        }
        return BAR;
    }

    private double pictureHeight() {
        return edit.pictures() == null || edit.length() == 0 ? 0 : Math.min(edit.pictures().getHeight(), getHeight() / 3);
    }

    /** @return Hoehe des Streifens mit den Vorschaubildern, 0 = keine */
    private double drawPictures(GraphicsContext g) {
        Image all = edit.pictures();
        if (all == null || edit.length() == 0) return 0;
        double height = pictureHeight();
        Rectangle2D first = edit.picture(0);
        double width = Math.max(8, first.getWidth() * height / Math.max(1, first.getHeight()));
        for (double x = 0; x < getWidth(); x += width) {
            Rectangle2D part = edit.picture(position(x + width / 2));
            g.drawImage(all, part.getMinX(), part.getMinY(), part.getWidth(), part.getHeight(), x, RULER, width, height);
        }
        return height;
    }

    private void line(GraphicsContext g, long position, double h) {
        double x = Math.round(x(position)) + 0.5;
        if (x >= 0 && x <= getWidth() + 1) g.strokeLine(x, 0, x, h);
    }
}
