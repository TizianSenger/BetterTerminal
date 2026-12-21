package dev.gimbal.ui;

import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyDoubleWrapper;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Rectangle;

/**
 * Zeigt ein Bild, das sich zoomen und verschieben laesst: Mausrad zoomt auf die Maus, Doppelklick wechselt zwischen
 * Einpassen und Originalgroesse. Betrachter und Bearbeitung benutzen dieselbe Flaeche.
 */
public final class ImageStage extends Pane {
    private static final double MARGIN = 32;
    private static final double MIN_ZOOM = 0.02;
    private static final double MAX_ZOOM = 40;

    private final ImageView view = new ImageView();
    private final ReadOnlyDoubleWrapper zoom = new ReadOnlyDoubleWrapper(1);
    private Runnable onLayout = () -> { };
    private double angle;
    private boolean fit = true;
    private double dragX;
    private double dragY;

    public ImageStage() {
        view.setPreserveRatio(true);
        view.setManaged(false);
        getChildren().add(view);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);
        setFocusTraversable(true);
        widthProperty().addListener((o, a, b) -> refit());
        heightProperty().addListener((o, a, b) -> refit());
        setOnScroll(e -> {
            if (e.getDeltaY() != 0) zoomBy(e.getDeltaY() > 0 ? 1.15 : 1 / 1.15, e.getX(), e.getY());
        });
    }

    /** Ziehen verschiebt das Bild, Doppelklick wechselt die Groesse. Die Bearbeitung entscheidet das je Werkzeug selbst. */
    public void enablePanning() {
        setOnMousePressed(e -> {
            requestFocus();
            startPan(e);
            if (e.getClickCount() == 2) {
                if (fit) actualSize();
                else fitToWindow();
            }
        });
        setOnMouseDragged(this::pan);
    }

    public void startPan(MouseEvent e) {
        dragX = e.getX() - view.getX();
        dragY = e.getY() - view.getY();
    }

    public void pan(MouseEvent e) {
        fit = false;
        view.setX(e.getX() - dragX);
        view.setY(e.getY() - dragY);
        onLayout.run();
    }

    /** Wird gerufen, wenn das Bild anders liegt; was darueber gezeichnet ist, muss dann mitziehen. */
    public void setOnLayout(Runnable r) {
        onLayout = r;
    }

    public ImageView view() {
        return view;
    }

    public Image image() {
        return view.getImage();
    }

    /** Ein anderes Bild: eingepasst und ungedreht. */
    public void show(Image image) {
        view.setImage(image);
        setAngle(0);
    }

    /** Dasselbe Bild in neuer Fassung: Zoom, Ausschnitt und Drehung bleiben. */
    public void replace(Image image) {
        view.setImage(image);
        if (image == null) return;
        if (fit) fitToWindow();
        else applyZoom();
    }

    public void setAngle(double degrees) {
        angle = degrees;
        view.setRotate(degrees);
        fitToWindow();
    }

    public double angle() {
        return angle;
    }

    public ReadOnlyDoubleProperty zoomProperty() {
        return zoom.getReadOnlyProperty();
    }

    private void refit() {
        if (fit) fitToWindow();
    }

    public void fitToWindow() {
        fit = true;
        if (image() == null || getWidth() <= 0) return;
        boolean sideways = angle % 180 != 0;
        double w = sideways ? image().getHeight() : image().getWidth();
        double h = sideways ? image().getWidth() : image().getHeight();
        zoom.set(Math.max(0.01, Math.min(1, Math.min((getWidth() - MARGIN) / w, (getHeight() - MARGIN) / h))));
        center();
    }

    public void actualSize() {
        if (image() == null) return;
        fit = false;
        zoom.set(1);
        center();
    }

    private void center() {
        view.setX((getWidth() - image().getWidth() * zoom.get()) / 2);
        view.setY((getHeight() - image().getHeight() * zoom.get()) / 2);
        applyZoom();
    }

    private void applyZoom() {
        view.setFitWidth(image().getWidth() * zoom.get());
        view.setFitHeight(image().getHeight() * zoom.get());
        view.setSmooth(zoom.get() < 4); // stark vergroessert: einzelne Pixel scharf zeigen
        onLayout.run();
    }

    public void zoomCentered(double factor) {
        zoomBy(factor, getWidth() / 2, getHeight() / 2);
    }

    /** Zoomt so, dass der Punkt (x, y) stehen bleibt. */
    public void zoomBy(double factor, double x, double y) {
        if (image() == null) return;
        double next = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom.get() * factor));
        double f = next / zoom.get();
        fit = false;
        zoom.set(next);
        view.setX(x - (x - view.getX()) * f);
        view.setY(y - (y - view.getY()) * f);
        applyZoom();
    }

    /** Punkt auf der Flaeche -> Bildpunkt. Gilt nur ungedreht. */
    public Point2D toImage(double x, double y) {
        return new Point2D((x - view.getX()) / zoom.get(), (y - view.getY()) / zoom.get());
    }

    /** Bildpunkt -> Punkt auf der Flaeche. Gilt nur ungedreht. */
    public Point2D toStage(double x, double y) {
        return new Point2D(view.getX() + x * zoom.get(), view.getY() + y * zoom.get());
    }

    /** Legt etwas ueber das Bild, etwa den Rahmen zum Zuschneiden. */
    public void overlay(Node node) {
        node.setManaged(false);
        getChildren().add(node);
    }
}
