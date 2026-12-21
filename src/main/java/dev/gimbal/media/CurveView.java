package dev.gimbal.media;

import dev.gimbal.media.Grade.Channel;
import dev.gimbal.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;

import java.util.function.Supplier;

/** Die Gradationskurve zum Anfassen, fuer alles zusammen oder je Farbe. Doppelklick setzt einen Punkt zurueck. */
final class CurveView extends VBox {
    /** Der Nutzer will diesen Stand. */
    interface Change {
        void to(Grade next, boolean amend);
    }

    private static final double HEIGHT = 190;
    private static final double PAD = 9;
    private static final double REACH = 26;

    private final Supplier<Grade> now;
    private final Change change;
    private final Canvas canvas = new Canvas();
    private final Region field = new Region() {
        {
            getChildren().add(canvas);
            getStyleClass().add("curve-field");
        }

        @Override
        protected double computePrefHeight(double width) {
            return HEIGHT;
        }

        @Override
        protected void layoutChildren() {
            canvas.setWidth(getWidth());
            canvas.setHeight(getHeight());
            draw();
        }
    };
    private Channel channel = Channel.ALL;
    private int point = -1;
    private boolean moved;

    CurveView(Supplier<Grade> now, Change change) {
        super(8);
        this.now = now;
        this.change = change;
        ToggleGroup group = new ToggleGroup();
        HBox dots = new HBox(6);
        dots.setAlignment(Pos.CENTER_LEFT);
        for (Channel c : Channel.values()) {
            ToggleButton b = new ToggleButton();
            b.getStyleClass().addAll("color-dot", "dot-" + c.name().toLowerCase(java.util.Locale.ROOT));
            b.setAccessibleText("Curve " + c.name().toLowerCase(java.util.Locale.ROOT));
            b.setTooltip(Ui.tooltip(c == Channel.ALL ? "All colors together" : "Only " + c.name().toLowerCase(java.util.Locale.ROOT)));
            b.setFocusTraversable(false);
            b.setToggleGroup(group);
            b.setSelected(c == channel);
            b.setOnAction(e -> {
                channel = c;
                draw();
            });
            dots.getChildren().add(b);
        }
        Ui.keepOneSelected(group);
        HBox head = new HBox(Ui.label("Curve", "section-title"), Ui.spacer(), dots);
        head.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(head, field);
        VBox.setVgrow(field, Priority.NEVER);
        field.setAccessibleText("Curve");
        field.setOnMouseMoved(e -> hover(nearest(e.getX(), e.getY())));
        field.setOnMouseExited(e -> {
            if (!e.isPrimaryButtonDown()) hover(-1);
        });
        field.setOnMousePressed(e -> {
            int near = (int) Math.round(Grade.clamp((e.getX() - PAD) / (field.getWidth() - 2 * PAD)) * (Curve.POINTS - 1));
            hover(near);
            moved = false;
            if (e.getClickCount() == 2) set(0);
        });
        field.setOnMouseDragged(e -> {
            double y = 1 - (e.getY() - PAD) / (field.getHeight() - 2 * PAD);
            set((y - point / (Curve.POINTS - 1.0)) / Curve.REACH);
        });
    }

    private void set(double offset) {
        change.to(now.get().with(channel.point(point), Math.abs(offset) < 0.03 ? 0 : offset), moved);
        moved = true;
    }

    private void hover(int next) {
        if (next == point) return;
        point = next;
        field.setCursor(next < 0 ? Cursor.DEFAULT : Cursor.V_RESIZE);
        draw();
    }

    private double height(int i) {
        return Grade.clamp(i / (Curve.POINTS - 1.0) + now.get().get(channel.point(i)) * Curve.REACH);
    }

    private int nearest(double x, double y) {
        double w = field.getWidth() - 2 * PAD;
        double h = field.getHeight() - 2 * PAD;
        for (int i = 0; i < Curve.POINTS; i++) {
            if (Math.hypot(PAD + i / (Curve.POINTS - 1.0) * w - x, PAD + (1 - height(i)) * h - y) < REACH) return i;
        }
        return -1;
    }

    void draw() {
        GraphicsContext g = canvas.getGraphicsContext2D();
        double w = canvas.getWidth() - 2 * PAD;
        double h = canvas.getHeight() - 2 * PAD;
        g.clearRect(0, 0, canvas.getWidth(), canvas.getHeight());
        if (w <= 0 || h <= 0) return;
        g.setLineWidth(1);
        g.setStroke(Color.gray(0.5, 0.18));
        for (int i = 0; i <= 4; i++) {
            g.strokeLine(PAD + i * w / 4, PAD, PAD + i * w / 4, PAD + h);
            g.strokeLine(PAD, PAD + i * h / 4, PAD + w, PAD + i * h / 4);
        }
        g.strokeLine(PAD, PAD + h, PAD + w, PAD);
        g.setLineCap(StrokeLineCap.ROUND);
        // Die anderen Kurven bleiben blass zu sehen, damit man weiss, dass sie auch wirken
        for (Channel c : Channel.values()) if (c != channel) curve(g, c, w, h, 0.3);
        curve(g, channel, w, h, 1);
        for (int i = 0; i < Curve.POINTS; i++) {
            double r = i == point ? 6.5 : 5;
            double x = PAD + i / (Curve.POINTS - 1.0) * w;
            double y = PAD + (1 - height(i)) * h;
            g.setFill(color(channel));
            g.fillOval(x - r, y - r, 2 * r, 2 * r);
            g.setStroke(Color.gray(0.08, 0.7));
            g.setLineWidth(1.5);
            g.strokeOval(x - r, y - r, 2 * r, 2 * r);
        }
    }

    private void curve(GraphicsContext g, Channel c, double w, double h, double opacity) {
        Curve curve = now.get().curve(c);
        g.setStroke(color(c).deriveColor(0, 1, 1, opacity));
        g.setLineWidth(opacity == 1 ? 2.2 : 1.2);
        g.beginPath();
        for (int i = 0; i <= 100; i++) g.lineTo(PAD + i / 100.0 * w, PAD + (1 - curve.at(i / 100.0)) * h);
        g.stroke();
    }

    private static Color color(Channel c) {
        return switch (c) {
            case ALL -> Color.gray(0.85);
            case RED -> Color.web("#ff5a5f");
            case GREEN -> Color.web("#3ecf8e");
            case BLUE -> Color.web("#4c8dff");
        };
    }
}
