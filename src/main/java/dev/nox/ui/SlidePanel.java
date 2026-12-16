package dev.nox.ui;

import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.scene.Cursor;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;

import java.util.function.DoubleConsumer;

/** Seitenleiste, die ein- und ausgleitet und sich am Rand in der Breite ziehen laesst. */
final class SlidePanel extends Region {
    private static final double MIN = 190;
    private static final double MAX = 620;
    private static final double GRIP = 6;

    private final Region content;
    private final Region grip = new Region();
    private final boolean leftSide;
    private final DoubleProperty shown = new SimpleDoubleProperty(0);
    private double width;
    private boolean open;

    SlidePanel(Region content, boolean leftSide, double width, DoubleConsumer onResized) {
        this.content = content;
        this.leftSide = leftSide;
        this.width = clamp(width);
        grip.setCursor(Cursor.H_RESIZE);
        getChildren().addAll(content, grip);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);
        setMinWidth(USE_PREF_SIZE);
        setVisible(false);
        shown.addListener((o, a, b) -> {
            setVisible(b.doubleValue() > 0.5);
            requestLayout();
        });
        grip.setOnMouseDragged(e -> {
            double x = sceneToLocal(e.getSceneX(), 0).getX();
            this.width = clamp(leftSide ? x : getWidth() - x);
            shown.set(this.width);
        });
        grip.setOnMouseReleased(e -> onResized.accept(this.width));
    }

    private static double clamp(double w) {
        return Math.max(MIN, Math.min(MAX, w));
    }

    void setOpen(boolean open, boolean animate) {
        if (this.open == open) return;
        this.open = open;
        if (animate) Ui.animate(shown, (Number) (open ? width : 0.0), 240, null);
        else shown.set(open ? width : 0);
    }

    @Override
    protected double computePrefWidth(double h) {
        return Math.round(shown.get());
    }

    @Override
    protected void layoutChildren() {
        // Der Inhalt behaelt beim Gleiten seine Breite, sonst wuerde er dauernd umbrechen.
        double w = getWidth();
        double h = getHeight();
        content.resizeRelocate(leftSide ? w - width : 0, 0, width, h);
        grip.resizeRelocate(leftSide ? w - GRIP : 0, 0, GRIP, h);
    }
}
