package dev.gimbal.media;

import dev.gimbal.core.Async;
import dev.gimbal.media.AudioEdit.State;
import dev.gimbal.theme.Theme;
import dev.gimbal.theme.ThemeManager;
import dev.gimbal.ui.Ui;
import javafx.beans.value.ChangeListener;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

/**
 * Die Wellenform mit Auswahl und Abspielstelle. Ziehen waehlt aus, ein Klick setzt die Stelle, das Mausrad zoomt auf
 * die Maus, mit Umschalt verschiebt es. Alle Stellen zaehlen im Schnitt.
 */
final class WaveView extends Region {
    /** So weit darf die Maus beim Klicken wackeln. */
    private static final double CLICK = 3;
    /** Weniger Werte zeigt auch der staerkste Zoom nicht. */
    private static final long CLOSEST = 200;
    /** So viele Werte je Bildpunkt sieht sich {@link #peaks} hoechstens an. */
    private static final int SAMPLES = 512;

    private final Canvas canvas = new Canvas();
    private final AudioEdit edit;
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

    /** @param moved der Nutzer hat eine andere Stelle oder Auswahl gewaehlt */
    WaveView(AudioEdit edit, ThemeManager themes, Runnable moved) {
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

    private void dragged(MouseEvent e) {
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
        Take take = edit.take();
        long from = viewFrom;
        long length = viewLength;
        Async.run(() -> peaks(take, from, length, width), found -> {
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
        if (hasSelection()) {
            g.setFill(Color.web(t.accent(), 0.2));
            g.fillRect(x(selectionFrom), 0, Math.max(1, x(selectionTo) - x(selectionFrom)), h);
        }
        Color normal = Color.web(t.accent());
        Color tooLoud = Color.web(t.ansi().get(1));
        for (int i = 0; i < peaks.length; i++) {
            double size = Math.max(1, Math.min(1, peaks[i]) * h * 0.9);
            g.setFill(peaks[i] > 1 ? tooLoud : normal);
            g.fillRect(i, (h - size) / 2, 1, size);
        }
        State now = edit.now();
        g.setStroke(Color.web(t.text(), 0.35));
        g.setLineDashes(3, 3);
        for (long joint : now.cuts().joints()) line(g, joint, h);
        g.setLineDashes();
        g.setStroke(Color.web(t.ansi().get(3)));
        for (long split : edit.splitPositions()) line(g, split, h);
        g.setStroke(Color.web(t.text()));
        line(g, cursor, h);
    }

    private void line(GraphicsContext g, long position, double h) {
        double x = Math.round(x(position)) + 0.5;
        if (x >= 0 && x <= getWidth() + 1) g.strokeLine(x, 0, x, h);
    }
}
