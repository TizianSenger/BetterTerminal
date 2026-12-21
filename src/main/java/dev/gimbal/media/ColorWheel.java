package dev.gimbal.media;

import dev.gimbal.media.Grade.Wheel;
import dev.gimbal.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.function.Supplier;

/** Ein Farbrad: Die Richtung ist der Farbton, der Abstand zur Mitte die Staerke. Doppelklick setzt es zurueck. */
final class ColorWheel extends VBox {
    private static final int PIXELS = 220;
    private static final double RING = 0.13;
    private static final WritableImage DISC = disc();

    private final Wheel wheel;
    private final Supplier<Grade> now;
    private final Canvas canvas = new Canvas();
    private final Region field = new Region() {
        {
            getChildren().add(canvas);
        }

        @Override
        public javafx.geometry.Orientation getContentBias() {
            return javafx.geometry.Orientation.HORIZONTAL;
        }

        @Override
        protected double computePrefHeight(double width) {
            return width; // immer rund
        }

        @Override
        protected void layoutChildren() {
            canvas.setWidth(getWidth());
            canvas.setHeight(getHeight());
            draw();
        }
    };
    private boolean moved;

    ColorWheel(Wheel wheel, Supplier<Grade> now, CurveView.Change change) {
        super(6);
        this.wheel = wheel;
        this.now = now;
        setAlignment(Pos.CENTER);
        setMinWidth(0);
        field.setMinSize(0, 0);
        field.setPrefWidth(80);
        field.setCursor(Cursor.CROSSHAIR);
        field.setAccessibleText(wheel.title);
        getChildren().addAll(field, Ui.label(wheel.title, "small", "muted"));
        field.setOnMousePressed(e -> {
            moved = false;
            if (e.getClickCount() == 2) change.to(now.get().with(wheel.tone(), 0), false);
        });
        field.setOnMouseDragged(e -> {
            double r = radius();
            double dx = e.getX() - field.getWidth() / 2;
            double dy = e.getY() - field.getHeight() / 2;
            double strength = Math.min(1, Math.hypot(dx, dy) / r);
            double hue = Math.toDegrees(Math.atan2(-dy, dx)) / 360;
            change.to(now.get().with(wheel.hue(), hue < 0 ? hue + 1 : hue).with(wheel.tone(), strength < 0.04 ? 0 : strength), moved);
            moved = true;
        });
    }

    private double radius() {
        return Math.min(field.getWidth(), field.getHeight()) / 2 * (1 - RING) - 2;
    }

    void draw() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.clearRect(0, 0, w, h);
        double size = Math.min(w, h);
        if (size < 8) return;
        g.drawImage(DISC, (w - size) / 2, (h - size) / 2, size, size);
        Grade grade = now.get();
        double strength = grade.get(wheel.tone());
        double angle = Math.toRadians(grade.get(wheel.hue()) * 360);
        double x = w / 2 + Math.cos(angle) * strength * radius();
        double y = h / 2 - Math.sin(angle) * strength * radius();
        if (strength > 0) {
            g.setStroke(Color.gray(1, 0.5));
            g.strokeLine(w / 2, h / 2, x, y);
        }
        double[] c = Grade.fromHsl(grade.get(wheel.hue()) * 360, 0.85 * Math.min(1, strength * 3), 0.6);
        g.setFill(Color.color(c[0], c[1], c[2]));
        g.fillOval(x - 6, y - 6, 12, 12);
        g.setStroke(Color.WHITE);
        g.setLineWidth(2);
        g.strokeOval(x - 6, y - 6, 12, 12);
    }

    /** Aussen ein kraeftiger Ring, innen eine dunkle Scheibe, die zum Rand hin farbiger wird. */
    private static WritableImage disc() {
        WritableImage out = new WritableImage(PIXELS, PIXELS);
        PixelWriter p = out.getPixelWriter();
        double half = PIXELS / 2.0;
        for (int y = 0; y < PIXELS; y++) {
            for (int x = 0; x < PIXELS; x++) {
                double dx = (x + 0.5 - half) / half;
                double dy = (half - y - 0.5) / half;
                double d = Math.hypot(dx, dy);
                double cover = Grade.clamp((1 - d) * half);
                if (cover == 0) continue;
                double edge = Grade.clamp((d - (1 - RING)) * half);
                double hue = Math.toDegrees(Math.atan2(dy, dx));
                double[] ring = Grade.fromHsl(hue, 0.85, 0.56);
                double[] inner = Grade.fromHsl(hue, 0.6 * d, 0.15 + 0.1 * d);
                p.setColor(x, y, Color.color(mix(inner[0], ring[0], edge), mix(inner[1], ring[1], edge), mix(inner[2], ring[2], edge), cover));
            }
        }
        return out;
    }

    private static double mix(double a, double b, double t) {
        return Grade.clamp(a + (b - a) * t);
    }
}
