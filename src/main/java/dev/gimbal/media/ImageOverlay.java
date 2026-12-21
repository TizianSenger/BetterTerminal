package dev.gimbal.media;

import dev.gimbal.media.ImageOps.Mark;
import dev.gimbal.ui.Surface;
import javafx.geometry.Point2D;
import javafx.scene.Cursor;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Ellipse;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polyline;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.Shape;
import javafx.scene.shape.StrokeLineCap;

/** Was beim Bearbeiten ueber dem Bild liegt: Rahmen zum Zuschneiden, Auswahl und die Form, die gerade entsteht. */
final class ImageOverlay {
    private static final Color SHADE = Color.color(0, 0, 0, 0.5);
    private static final double HANDLE = 8;

    private final Surface stage;
    private final Pane layer = new Pane();

    ImageOverlay(Surface stage) {
        this.stage = stage;
        layer.setMouseTransparent(true);
        stage.overlay(layer);
    }

    void clear() {
        layer.getChildren().clear();
    }

    /** Alles ausserhalb des Rahmens wird dunkler. Koordinaten wie ueberall hier in Bildpunkten. */
    void crop(CropBox c, double width, double height) {
        shade(0, 0, width, c.y());
        shade(0, c.y() + c.height(), width, height - c.y() - c.height());
        shade(0, c.y(), c.x(), c.height());
        shade(c.x() + c.width(), c.y(), width - c.x() - c.width(), c.height());
        Rectangle frame = rectangle(c.x(), c.y(), c.width(), c.height());
        frame.setFill(null);
        frame.setStroke(Color.WHITE);
        layer.getChildren().add(frame);
        for (CropBox.Grip g : CropBox.Grip.values()) {
            if (g == CropBox.Grip.MOVE) continue;
            Point2D p = stage.toStage(c.x() + c.width() * (g.dx + 1) / 2, c.y() + c.height() * (g.dy + 1) / 2);
            Rectangle handle = new Rectangle(p.getX() - HANDLE / 2, p.getY() - HANDLE / 2, HANDLE, HANDLE);
            handle.setFill(Color.WHITE);
            layer.getChildren().add(handle);
        }
    }

    private void shade(double x, double y, double w, double h) {
        if (w <= 0 || h <= 0) return;
        Rectangle r = rectangle(x, y, w, h);
        r.setFill(SHADE);
        layer.getChildren().add(r);
    }

    /** @param b links, oben, rechts, unten */
    void selection(double[] b) {
        // Zwei Linien uebereinander, damit die Auswahl auf hellem und dunklem Grund zu sehen ist
        for (Color c : new Color[]{Color.BLACK, Color.WHITE}) {
            Rectangle r = rectangle(b[0], b[1], b[2] - b[0], b[3] - b[1]);
            r.setFill(null);
            r.setStroke(c);
            if (c == Color.WHITE) r.getStrokeDashArray().setAll(5.0, 5.0);
            layer.getChildren().add(r);
        }
    }

    /** Vorschau einer Form, solange die Maus gedrueckt ist. Die endgueltige zeichnet {@link ImageOps#draw}. */
    void mark(Mark m) {
        double[] box = ImageOps.bounds(m);
        Rectangle r = rectangle(box[0], box[1], box[2] - box[0], box[3] - box[1]);
        Shape shape = switch (m.shape()) {
            case RECT, HIGHLIGHT -> r;
            case ELLIPSE -> new Ellipse(r.getX() + r.getWidth() / 2, r.getY() + r.getHeight() / 2, r.getWidth() / 2, r.getHeight() / 2);
            case PEN -> {
                Polyline line = new Polyline();
                for (double[] q : m.points()) {
                    Point2D p = stage.toStage(q[0], q[1]);
                    line.getPoints().addAll(p.getX(), p.getY());
                }
                yield line;
            }
            default -> {
                double[] last = m.points().get(m.points().size() - 1);
                Point2D p = stage.toStage(m.points().get(0)[0], m.points().get(0)[1]);
                Point2D q = stage.toStage(last[0], last[1]);
                yield new Line(p.getX(), p.getY(), q.getX(), q.getY());
            }
        };
        Color color = Color.rgb(m.argb() >> 16 & 0xFF, m.argb() >> 8 & 0xFF, m.argb() & 0xFF);
        boolean marker = m.shape() == ImageOps.Shape.HIGHLIGHT;
        shape.setFill(marker ? color.deriveColor(0, 1, 1, 0.35) : null);
        shape.setStroke(marker ? null : color);
        shape.setStrokeWidth(Math.max(1, m.width() * stage.zoomProperty().get()));
        shape.setStrokeLineCap(StrokeLineCap.ROUND);
        layer.getChildren().add(shape);
    }

    private Rectangle rectangle(double x, double y, double w, double h) {
        // Ueber beide Ecken, denn ein gedrehtes Video vertauscht Breite und Hoehe
        Point2D p = stage.toStage(x, y);
        Point2D q = stage.toStage(x + w, y + h);
        return new Rectangle(Math.min(p.getX(), q.getX()), Math.min(p.getY(), q.getY()), Math.abs(q.getX() - p.getX()), Math.abs(q.getY() - p.getY()));
    }

    static Cursor cursor(CropBox.Grip grip) {
        return switch (grip) {
            case NW, SE -> Cursor.NW_RESIZE;
            case NE, SW -> Cursor.NE_RESIZE;
            case N, S -> Cursor.V_RESIZE;
            case E, W -> Cursor.H_RESIZE;
            case MOVE -> Cursor.MOVE;
        };
    }
}
