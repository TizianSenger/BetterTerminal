package dev.gimbal.media;

import dev.gimbal.ui.Ui;
import javafx.geometry.Bounds;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;

import java.util.function.Supplier;

/** Vorher und nachher nebeneinander: links vom Schieber das Original, rechts das Ergebnis. */
final class CompareSlider {
    private static final double HANDLE = 34;
    /** Nicht in der Mitte, dort liegen oft die Griffe eines Bereichs. */
    private static final double HANDLE_AT = 0.8;

    private final Supplier<Bounds> frame;
    private final Pane layer = new Pane();
    private final ImageView before = new ImageView();
    private final Rectangle clip = new Rectangle();
    private final Region line = new Region();
    private final StackPane handle = new StackPane(Ui.icon("fth-code"));
    private final Label left = Ui.label("Before", "compare-tag");
    private final Label right = Ui.label("After", "compare-tag");
    private double part = 0.5;

    /** @param frame wo das Bild liegt. @param moved der Schieber steht woanders */
    CompareSlider(Supplier<Bounds> frame, Runnable moved) {
        this.frame = frame;
        layer.setPickOnBounds(false);
        layer.setVisible(false);
        before.setClip(clip);
        before.setMouseTransparent(true);
        line.getStyleClass().add("compare-line");
        line.setMouseTransparent(true);
        handle.getStyleClass().add("compare-handle");
        handle.setCursor(Cursor.H_RESIZE);
        handle.setAccessibleText("Before and after");
        left.setMouseTransparent(true);
        right.setMouseTransparent(true);
        layer.getChildren().addAll(before, line, left, right, handle);
        layer.getChildren().forEach(n -> n.setManaged(false));
        handle.setOnMousePressed(e -> e.consume());
        handle.setOnMouseReleased(e -> e.consume());
        handle.setOnMouseDragged(e -> {
            Bounds b = frame.get();
            part = Grade.clamp((layer.sceneToLocal(e.getSceneX(), e.getSceneY()).getX() - b.getMinX()) / Math.max(1, b.getWidth()));
            place();
            moved.run();
            e.consume();
        });
    }

    Pane layer() {
        return layer;
    }

    boolean on() {
        return layer.isVisible();
    }

    /** @param image das Original; null, wenn es sowieso schon darunter liegt */
    void show(boolean on, Image image) {
        layer.setVisible(on);
        before.setImage(image);
        place();
    }

    /** So viel vom Bild zeigt links das Original. */
    double part() {
        return part;
    }

    void place() {
        if (!on()) return;
        Bounds b = frame.get();
        double x = b.getMinX() + b.getWidth() * part;
        before.relocate(b.getMinX(), b.getMinY());
        before.setFitWidth(b.getWidth());
        before.setFitHeight(b.getHeight());
        clip.setWidth(b.getWidth() * part);
        clip.setHeight(b.getHeight());
        line.resizeRelocate(x - 1, b.getMinY(), 2, b.getHeight());
        handle.resizeRelocate(x - HANDLE / 2, b.getMinY() + b.getHeight() * HANDLE_AT - HANDLE / 2, HANDLE, HANDLE);
        for (Label tag : new Label[]{left, right}) tag.autosize();
        left.relocate(b.getMinX() + 10, b.getMinY() + 10);
        right.relocate(b.getMaxX() - right.getWidth() - 10, b.getMinY() + 10);
    }
}
