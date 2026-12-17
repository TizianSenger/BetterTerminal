package dev.gimbal.ui;

import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.scene.Cursor;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;

import java.util.function.DoubleConsumer;

/** Leiste am Rand, die ein- und ausgleitet und sich in der Breite (unten: in der Hoehe) ziehen laesst. */
final class SlidePanel extends Region {
    enum Edge { LEFT, RIGHT, BOTTOM }

    private static final double GRIP = 5;

    private final Region content;
    private final Region grip = new Region();
    private final Edge edge;
    private final double min;
    private final DoubleProperty shown = new SimpleDoubleProperty(0);
    private double wanted;
    private double limit = Double.MAX_VALUE;
    private boolean open;
    private Runnable stopSliding = () -> { };

    SlidePanel(Region content, Edge edge, double min, double size, DoubleConsumer onResized) {
        this.content = content;
        this.edge = edge;
        this.min = min;
        this.wanted = Math.max(min, size);
        grip.setCursor(edge == Edge.BOTTOM ? Cursor.V_RESIZE : Cursor.H_RESIZE);
        getChildren().addAll(content, grip);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);
        setVisible(false);
        shown.addListener((o, a, b) -> {
            setVisible(b.doubleValue() > 0.5);
            requestLayout();
        });
        grip.setOnMouseDragged(e -> {
            var p = sceneToLocal(e.getSceneX(), e.getSceneY());
            wanted = Math.max(min, Math.min(limit, switch (edge) {
                case LEFT -> p.getX();
                case RIGHT -> getWidth() - p.getX();
                case BOTTOM -> getHeight() - p.getY();
            }));
            shown.set(size());
        });
        grip.setOnMouseReleased(e -> onResized.accept(wanted));
    }

    /** Tatsaechliche Groesse: so gross wie gewuenscht, aber nie groesser als der Platz erlaubt. */
    double size() {
        return Math.max(min, Math.min(limit, wanted));
    }

    double min() { return min; }

    void setLimit(double limit) {
        this.limit = limit;
        if (open && shown.get() != size()) shown.set(size());
        requestLayout();
    }

    boolean isOpen() { return open; }

    void setOpen(boolean open, boolean animate) {
        if (this.open == open) return;
        this.open = open;
        stopSliding.run(); // sonst gleitet die Leiste weiter auf, obwohl sie gerade zugeht
        if (animate) stopSliding = Ui.animate(shown, (Number) (open ? size() : 0.0), 160, null);
        else shown.set(open ? size() : 0);
    }

    @Override
    protected double computePrefWidth(double h) {
        return edge == Edge.BOTTOM ? 100 : Math.round(shown.get());
    }

    @Override
    protected double computePrefHeight(double w) {
        return edge == Edge.BOTTOM ? Math.round(shown.get()) : 100;
    }

    @Override
    protected double computeMinWidth(double h) {
        return edge == Edge.BOTTOM ? 0 : computePrefWidth(h);
    }

    @Override
    protected double computeMinHeight(double w) {
        return edge == Edge.BOTTOM ? computePrefHeight(w) : 0;
    }

    @Override
    protected double computeMaxHeight(double w) {
        return edge == Edge.BOTTOM ? computePrefHeight(w) : Double.MAX_VALUE;
    }

    @Override
    protected void layoutChildren() {
        // Der Inhalt behaelt beim Gleiten seine Groesse, sonst wuerde er dauernd umbrechen.
        double w = getWidth();
        double h = getHeight();
        double s = size();
        switch (edge) {
            case LEFT -> {
                content.resizeRelocate(w - s, 0, s, h);
                grip.resizeRelocate(w - GRIP, 0, GRIP, h);
            }
            case RIGHT -> {
                content.resizeRelocate(0, 0, s, h);
                grip.resizeRelocate(0, 0, GRIP, h);
            }
            case BOTTOM -> {
                content.resizeRelocate(0, 0, w, s);
                grip.resizeRelocate(0, 0, w, GRIP);
            }
        }
    }
}
