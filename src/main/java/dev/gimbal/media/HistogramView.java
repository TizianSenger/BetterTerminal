package dev.gimbal.media;

import dev.gimbal.media.Grade.Param;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.effect.BlendMode;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

/**
 * Wie sich Helligkeit und Farben verteilen. Man kann es anfassen: Jeder Abschnitt gehoert zu einem Regler, Ziehen nach
 * rechts macht genau diese Toene heller.
 */
final class HistogramView extends Region {
    /** Von links nach rechts, jeder ein Fuenftel der Breite. */
    private static final Param[] ZONES = {Param.BLACKS, Param.SHADOWS, Param.EXPOSURE, Param.HIGHLIGHTS, Param.WHITES};
    private static final Color[] COLORS = {Color.web("#ff5a5f"), Color.web("#3ecf8e"), Color.web("#4c8dff")};
    private static final double HEIGHT = 96;
    /** Volle Breite ziehen ist so viel vom Regler. */
    private static final double FACTOR = 2;

    /** Der Nutzer zieht an einem Regler. */
    interface Pull {
        double value(Param p);

        void change(Param p, double value, boolean amend);
    }

    private final Canvas canvas = new Canvas();
    private final Pull pull;
    private int[][] counts = new int[4][256];
    private int zone = -1;
    private double from;
    private double start;
    private boolean moved;

    HistogramView(Pull pull) {
        this.pull = pull;
        getChildren().add(canvas);
        getStyleClass().add("histogram");
        setCursor(Cursor.H_RESIZE);
        setAccessibleText("Histogram");
        setOnMouseMoved(e -> hover((int) Math.max(0, Math.min(4, e.getX() / getWidth() * 5))));
        setOnMouseExited(e -> {
            if (!e.isPrimaryButtonDown()) hover(-1);
        });
        setOnMousePressed(e -> {
            hover((int) Math.max(0, Math.min(4, e.getX() / getWidth() * 5)));
            from = e.getX();
            start = pull.value(ZONES[zone]);
            moved = false;
            if (e.getClickCount() == 2) pull.change(ZONES[zone], 0, false);
        });
        setOnMouseDragged(e -> {
            Param p = ZONES[zone];
            pull.change(p, p.inside(start + (e.getX() - from) / getWidth() * FACTOR), moved);
            moved = true;
        });
    }

    private void hover(int next) {
        if (next == zone) return;
        zone = next;
        draw();
    }

    /** @param next von {@link Develop#histogram} */
    void show(int[][] next) {
        counts = next;
        draw();
    }

    @Override
    protected double computePrefHeight(double width) {
        return HEIGHT;
    }

    @Override
    protected void layoutChildren() {
        if (canvas.getWidth() == getWidth() && canvas.getHeight() == getHeight()) return;
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        draw();
    }

    private void draw() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        double w = getWidth();
        double h = getHeight();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.clearRect(0, 0, w, h);
        double max = 1;
        // Ganz links und rechts stehen oft einzelne riesige Balken, sie wuerden den Rest platt druecken
        for (int c = 0; c < 3; c++) for (int i = 3; i < 253; i++) max = Math.max(max, soft(counts[c], i));
        if (zone >= 0) {
            g.setFill(Color.gray(0.6, 0.14));
            g.fillRect(zone * w / 5, 0, w / 5, h);
        }
        g.setGlobalBlendMode(BlendMode.SCREEN);
        for (int c = 0; c < 3; c++) {
            g.setFill(COLORS[c].deriveColor(0, 1, 1, 0.75));
            g.beginPath();
            g.moveTo(0, h);
            for (int i = 0; i < 256; i++) g.lineTo(i / 255.0 * w, h - Math.min(1, soft(counts[c], i) / max) * (h - 6));
            g.lineTo(w, h);
            g.closePath();
            g.fill();
        }
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        clipped(g, w);
        if (zone < 0) return;
        g.setFill(Color.gray(0.75));
        g.setFont(Font.font(12));
        Param p = ZONES[zone];
        boolean right = zone > 2;
        g.setTextAlign(right ? TextAlignment.LEFT : TextAlignment.RIGHT);
        g.fillText(p.title + "  " + Math.round(pull.value(p) * 100), right ? 8 : w - 8, 16);
    }

    /** Geglaettet: Nach jeder Rechnung mit 8 Bit haette die Kurve sonst Zacken und Luecken. */
    private static double soft(int[] counts, int i) {
        double sum = 0;
        double weight = 0;
        for (int d = -3; d <= 3; d++) {
            if (i + d < 0 || i + d > 255) continue;
            double f = 4 - Math.abs(d);
            sum += f * counts[i + d];
            weight += f;
        }
        return sum / weight;
    }

    /** Kleine Dreiecke warnen, wenn Schwarz oder Weiss keine Zeichnung mehr hat. */
    private void clipped(GraphicsContext g, double w) {
        long all = 0;
        for (int n : counts[3]) all += n;
        if (all == 0) return;
        g.setFill(Color.gray(0.85));
        if (counts[3][0] > all * 0.01) g.fillPolygon(new double[]{4, 14, 4}, new double[]{4, 4, 14}, 3);
        if (counts[3][255] > all * 0.01) g.fillPolygon(new double[]{w - 4, w - 14, w - 4}, new double[]{4, 4, 14}, 3);
    }
}
