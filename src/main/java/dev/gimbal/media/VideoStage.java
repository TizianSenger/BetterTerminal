package dev.gimbal.media;

import dev.gimbal.media.ImageOps.Box;
import dev.gimbal.ui.Surface;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyDoubleWrapper;
import javafx.geometry.Point2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.scene.shape.Rectangle;

import java.util.function.Consumer;

/**
 * Das Video, eingepasst und gedreht, mit dem Rahmen zum Zuschneiden. Bildpunkte zaehlen immer im ungedrehten Original,
 * auch wenn die Vorschau kleiner ist.
 */
final class VideoStage extends Pane implements Surface {
    private static final double MARGIN = 16;
    private static final double REACH = 8;

    private final MediaView view;
    private final double width;
    private final double height;
    private final Consumer<Box> cropped;
    private final ImageOverlay overlay;
    private final ReadOnlyDoubleWrapper zoom = new ReadOnlyDoubleWrapper(1);
    private int turns;
    private boolean cropping;
    private double ratio;
    private CropBox crop;
    private CropBox.Grip grip;
    private Point2D from;

    /** @param cropped der Nutzer hat einen neuen Rahmen gezogen */
    VideoStage(MediaPlayer player, double width, double height, Consumer<Box> cropped) {
        this.width = width;
        this.height = height;
        this.cropped = cropped;
        view = new MediaView(player);
        view.setPreserveRatio(false);
        view.setManaged(false);
        getChildren().add(view);
        overlay = new ImageOverlay(this);
        getStyleClass().add("video-stage");
        setMinSize(0, 0);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);
        setOnMousePressed(this::pressed);
        setOnMouseDragged(this::dragged);
        setOnMouseReleased(e -> released());
    }

    @Override
    protected void layoutChildren() {
        boolean sideways = sideways();
        double w = sideways ? height : width;
        double h = sideways ? width : height;
        zoom.set(Math.max(0.01, Math.min(1, Math.min((getWidth() - MARGIN) / w, (getHeight() - MARGIN) / h))));
        view.setFitWidth(width * zoom.get());
        view.setFitHeight(height * zoom.get());
        view.setRotate(turns * 90.0);
        view.relocate((getWidth() - width * zoom.get()) / 2, (getHeight() - height * zoom.get()) / 2);
        draw();
    }

    void show(Box box, int quarterTurns) {
        turns = quarterTurns;
        crop = box == null ? null : new CropBox(box.x(), box.y(), box.width(), box.height());
        requestLayout();
    }

    private boolean sideways() {
        return turns == 1 || turns == 3;
    }

    void setCropping(boolean on) {
        cropping = on;
        setCursor(on ? Cursor.CROSSHAIR : Cursor.DEFAULT);
    }

    /** @param wanted Breite durch Hoehe, wie man es sieht; 0 = frei */
    void setRatio(double wanted) {
        ratio = sideways() && wanted > 0 ? 1 / wanted : wanted;
        if (wanted > 0) cropped.accept(CropBox.centered(width, height, ratio).toBox());
    }

    private void draw() {
        overlay.clear();
        if (crop != null) overlay.crop(crop, width, height);
    }

    private void pressed(MouseEvent e) {
        if (!cropping) return;
        from = toImage(e.getX(), e.getY());
        grip = crop == null ? null : crop.gripAt(from.getX(), from.getY(), REACH / zoom.get());
    }

    private void dragged(MouseEvent e) {
        if (from == null) return;
        Point2D p = toImage(e.getX(), e.getY());
        if (grip == null) {
            crop = CropBox.between(from.getX(), from.getY(), p.getX(), p.getY(), ratio, width, height);
        } else {
            crop = crop.drag(grip, p.getX() - from.getX(), p.getY() - from.getY(), ratio, width, height);
            from = p;
        }
        draw();
    }

    private void released() {
        if (from == null) return;
        from = null;
        if (crop != null) cropped.accept(crop.toBox());
    }

    @Override
    public Point2D toStage(double x, double y) {
        Point2D p = turn(x - width / 2, y - height / 2, turns);
        return new Point2D(getWidth() / 2 + p.getX() * zoom.get(), getHeight() / 2 + p.getY() * zoom.get());
    }

    @Override
    public Point2D toImage(double x, double y) {
        Point2D p = turn((x - getWidth() / 2) / zoom.get(), (y - getHeight() / 2) / zoom.get(), 4 - turns);
        return new Point2D(p.getX() + width / 2, p.getY() + height / 2);
    }

    private static Point2D turn(double x, double y, int quarters) {
        return switch (quarters % 4) {
            case 1 -> new Point2D(-y, x);
            case 2 -> new Point2D(-x, -y);
            case 3 -> new Point2D(y, -x);
            default -> new Point2D(x, y);
        };
    }

    @Override
    public ReadOnlyDoubleProperty zoomProperty() {
        return zoom.getReadOnlyProperty();
    }

    @Override
    public void overlay(Node node) {
        node.setManaged(false);
        getChildren().add(node);
    }
}
