package dev.gimbal.media;

import dev.gimbal.media.Area.Kind;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Cursor;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Ellipse;
import javafx.scene.shape.Line;
import javafx.scene.shape.Shape;

import java.util.List;
import java.util.function.Supplier;

/** Die Griffe eines {@link Area Bereichs} auf dem Bild. Kennt nur die Flaeche, auf der das fertige Bild gerade liegt. */
final class AreaHandles {
    /** Die Bereiche des Bildes und welcher ausgewaehlt ist. */
    interface Subject {
        List<Area> areas();

        /** @return -1 = keiner */
        int selected();

        void select(int index);

        /** @param amend gehoert noch zur vorigen Aenderung */
        void change(int index, Area next, boolean amend);
    }

    private enum Grip { MOVE, START, END, RIGHT, BOTTOM }

    private static final double REACH = 12;
    private static final double DOT = 7;

    private final Pane layer = new Pane();
    private final Supplier<Bounds> frame;
    private final Subject subject;
    private boolean active;
    private Grip grip;
    private Area pressed;
    private Point2D from;
    private boolean moved;

    /** @param frame wo das fertige Bild liegt */
    AreaHandles(Supplier<Bounds> frame, Subject subject) {
        this.frame = frame;
        this.subject = subject;
        layer.setMouseTransparent(true);
    }

    Pane layer() {
        return layer;
    }

    /** Nur wer die Seite mit den Bereichen offen hat, sieht die Griffe. */
    void setActive(boolean on) {
        active = on;
        draw();
    }

    boolean active() {
        return active;
    }

    private Area current() {
        int i = subject.selected();
        return i >= 0 && i < subject.areas().size() ? subject.areas().get(i) : null;
    }

    private Point2D toStage(double x, double y) {
        Bounds b = frame.get();
        return new Point2D(b.getMinX() + x * b.getWidth(), b.getMinY() + y * b.getHeight());
    }

    private Point2D toFrame(double x, double y) {
        Bounds b = frame.get();
        return new Point2D((x - b.getMinX()) / Math.max(1, b.getWidth()), (y - b.getMinY()) / Math.max(1, b.getHeight()));
    }

    private Point2D place(Area a, Grip g) {
        return switch (g) {
            case START -> toStage(a.x(), a.y());
            case END -> toStage(a.x2(), a.y2());
            case RIGHT -> toStage(a.x2(), a.y());
            case BOTTOM -> toStage(a.x(), a.y2());
            case MOVE -> a.kind() == Kind.LINEAR ? toStage((a.x() + a.x2()) / 2, (a.y() + a.y2()) / 2) : toStage(a.x(), a.y());
        };
    }

    private static List<Grip> grips(Area a) {
        if (a.kind() == Kind.MASK) return List.of(); // liegt fest auf dem Motiv
        return a.kind() == Kind.LINEAR ? List.of(Grip.START, Grip.END, Grip.MOVE) : List.of(Grip.RIGHT, Grip.BOTTOM, Grip.MOVE);
    }

    private Grip gripAt(Area a, double x, double y) {
        for (Grip g : grips(a)) if (place(a, g).distance(x, y) < REACH) return g;
        return null;
    }

    Cursor cursor(double x, double y) {
        Area a = current();
        return a != null && gripAt(a, x, y) != null ? Cursor.HAND : Cursor.DEFAULT;
    }

    /** @return false, wenn dort nichts zu greifen ist */
    boolean pressed(double x, double y) {
        Area a = current();
        grip = a == null ? null : gripAt(a, x, y);
        if (grip == null) {
            for (int i = 0; i < subject.areas().size(); i++) {
                if (subject.areas().get(i).kind() == Kind.MASK || place(subject.areas().get(i), Grip.MOVE).distance(x, y) >= REACH) continue;
                subject.select(i);
                grip = Grip.MOVE;
            }
        }
        pressed = current();
        from = toFrame(x, y);
        moved = false;
        return grip != null;
    }

    /** True, solange ein Griff gedrueckt ist. */
    boolean holding() {
        return grip != null;
    }

    void dragged(double x, double y) {
        if (grip == null) return;
        Point2D p = toFrame(x, y);
        double dx = p.getX() - from.getX();
        double dy = p.getY() - from.getY();
        Area a = pressed;
        Area next = switch (grip) {
            case MOVE -> a.moved(dx, dy);
            case START -> new Area(a.kind(), a.x() + dx, a.y() + dy, a.x2(), a.y2(), a.inverted(), a.grade());
            case END -> a.stretched(a.x2() + dx, a.y2() + dy);
            case RIGHT -> a.stretched(a.x2() + dx, a.y2());
            case BOTTOM -> a.stretched(a.x2(), a.y2() + dy);
        };
        subject.change(subject.selected(), next, moved);
        moved = true;
    }

    void released() {
        grip = null;
    }

    void draw() {
        layer.getChildren().clear();
        if (!active) return;
        Area chosen = current();
        for (Area a : subject.areas()) {
            if (a == chosen || a.kind() == Kind.MASK) continue;
            dot(place(a, Grip.MOVE), Color.gray(0.8, 0.7));
        }
        if (chosen == null || chosen.kind() == Kind.MASK) return;
        if (chosen.kind() == Kind.LINEAR) linear(chosen);
        else radial(chosen);
        for (Grip g : grips(chosen)) dot(place(chosen, g), g == Grip.MOVE ? Color.web("#ff5a5f") : Color.WHITE);
    }

    /** Zwei Linien quer zur Richtung: vor der ersten wirkt der Bereich ganz, hinter der zweiten gar nicht. */
    private void linear(Area a) {
        Point2D p = place(a, Grip.START);
        Point2D q = place(a, Grip.END);
        Point2D across = new Point2D(-(q.getY() - p.getY()), q.getX() - p.getX());
        if (across.magnitude() < 1) return;
        Bounds b = frame.get();
        Point2D half = across.normalize().multiply(Math.max(b.getWidth(), b.getHeight()) * 0.35);
        line(p.subtract(half), p.add(half), false);
        line(q.subtract(half), q.add(half), true);
        line(p, q, true);
    }

    private void radial(Area a) {
        Point2D c = place(a, Grip.MOVE);
        double rx = Math.abs(place(a, Grip.RIGHT).getX() - c.getX());
        double ry = Math.abs(place(a, Grip.BOTTOM).getY() - c.getY());
        outlined(new Ellipse(c.getX(), c.getY(), rx, ry), false);
        outlined(new Ellipse(c.getX(), c.getY(), rx * 0.35, ry * 0.35), true);
    }

    private void line(Point2D a, Point2D b, boolean dashed) {
        outlined(new Line(a.getX(), a.getY(), b.getX(), b.getY()), dashed);
    }

    /** Ein dunkler Schein darunter, damit die Linie auch auf hellem Himmel zu sehen ist. */
    private void outlined(Shape s, boolean dashed) {
        s.setFill(null);
        s.setStroke(Color.gray(1, dashed ? 0.7 : 0.95));
        s.setStrokeWidth(1.5);
        if (dashed) s.getStrokeDashArray().setAll(6.0, 6.0);
        s.setEffect(new javafx.scene.effect.DropShadow(3, Color.gray(0, 0.8)));
        layer.getChildren().add(s);
    }

    private void dot(Point2D p, Color fill) {
        Circle c = new Circle(p.getX(), p.getY(), DOT, fill);
        c.setStroke(Color.gray(0.05, 0.8));
        c.setStrokeWidth(1.5);
        layer.getChildren().add(c);
    }
}
