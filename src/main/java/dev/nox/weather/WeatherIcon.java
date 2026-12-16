package dev.nox.weather;

import dev.nox.ui.Ui;
import javafx.animation.Animation;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.RotateTransition;
import javafx.animation.Timeline;
import javafx.animation.TranslateTransition;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Paint;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.Shape;
import javafx.scene.shape.StrokeLineCap;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;

/** Gezeichnetes, animiertes Wetter-Icon. Intern 64x64, auf jede Groesse skalierbar. */
public final class WeatherIcon extends Region {
    private static final Paint SUN = gradient("#ffe08a", "#ffb238");
    private static final Paint MOON = gradient("#f4f1ff", "#c3c8f0");
    private static final Paint CLOUD = gradient("#fdfeff", "#c3cfe2");
    private static final Paint DARK_CLOUD = gradient("#b4c0d6", "#8391ad");
    private static final Color RAIN = Color.web("#5cb2ff");

    private final double size;
    private final Group art = new Group();
    private final List<Animation> animations = new ArrayList<>();
    private final boolean always;

    /** @param always true = laeuft dauerhaft; false = nur solange die Maus darueber ist */
    public WeatherIcon(WeatherKind kind, boolean day, double size, boolean always) {
        this.size = size;
        this.always = always;
        art.setAutoSizeChildren(false);
        getChildren().add(art);
        art.setManaged(false);
        art.getTransforms().add(new javafx.scene.transform.Scale(size / 64, size / 64));
        setMinSize(size, size);
        setPrefSize(size, size);
        setMaxSize(size, size);

        switch (kind) {
            case CLEAR -> art.getChildren().add(day ? sun(32, 32, 13) : moon(32, 32, 1));
            case PARTLY_CLOUDY -> art.getChildren().addAll(day ? sun(24, 24, 10) : moon(24, 23, 0.75),
                    drifting(cloud(CLOUD, 8, 8)));
            case CLOUDY -> {
                Node back = cloud(DARK_CLOUD, 14, -5);
                back.setScaleX(0.8);
                back.setScaleY(0.8);
                art.getChildren().addAll(drifting(back), cloud(CLOUD, 0, 5));
            }
            case FOG -> {
                art.getChildren().add(cloud(CLOUD, 0, -5));
                for (int i = 0; i < 3; i++) art.getChildren().add(fogLine(47 + i * 6, i));
            }
            case DRIZZLE -> precipitation(CLOUD, 3, false);
            case RAIN -> precipitation(DARK_CLOUD, 5, false);
            case SNOW -> precipitation(CLOUD, 5, true);
            case THUNDER -> {
                precipitation(DARK_CLOUD, 3, false);
                art.getChildren().add(bolt());
            }
        }
        if (always) {
            sceneProperty().addListener((o, a, s) -> play(s != null));
        }
    }

    /** Fuer Icons, die nur bei Bedarf laufen, z. B. beim Ueberfahren der Karte. */
    public void play(boolean on) {
        for (Animation a : animations) {
            if (on && Ui.animations()) a.play();
            else a.pause();
        }
    }

    @Override
    protected void layoutChildren() {
        art.relocate(0, 0);
        art.setLayoutX(0);
        art.setLayoutY(0);
    }

    private static LinearGradient gradient(String top, String bottom) {
        return new LinearGradient(0, 0, 0.3, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web(top)), new Stop(1, Color.web(bottom)));
    }

    private Node sun(double x, double y, double r) {
        Group rays = new Group();
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * i / 4;
            Line l = new Line(x + Math.cos(a) * (r + 4), y + Math.sin(a) * (r + 4),
                    x + Math.cos(a) * (r + 9), y + Math.sin(a) * (r + 9));
            l.setStroke(Color.web("#ffc555"));
            l.setStrokeWidth(3);
            l.setStrokeLineCap(StrokeLineCap.ROUND);
            rays.getChildren().add(l);
        }
        RotateTransition spin = new RotateTransition(Duration.seconds(18), rays);
        spin.setByAngle(360);
        spin.setInterpolator(Interpolator.LINEAR);
        spin.setCycleCount(Animation.INDEFINITE);
        animations.add(spin);
        Circle core = new Circle(x, y, r, SUN);
        return new Group(rays, core);
    }

    private Node moon(double x, double y, double scale) {
        Shape crescent = Shape.subtract(new Circle(x, y, 17 * scale), new Circle(x + 8 * scale, y - 6 * scale, 14 * scale));
        crescent.setFill(MOON);
        RotateTransition rock = new RotateTransition(Duration.seconds(4), crescent);
        rock.setFromAngle(-5);
        rock.setToAngle(5);
        rock.setAutoReverse(true);
        rock.setCycleCount(Animation.INDEFINITE);
        animations.add(rock);
        return crescent;
    }

    private static Node cloud(Paint fill, double dx, double dy) {
        SVGPath p = new SVGPath();
        p.setContent("M18 46 a11 11 0 0 1 -1 -21.9 a15 15 0 0 1 28.6 -2.6 a12.5 12.5 0 0 1 1.4 24.5 Z");
        p.setFill(fill);
        Group g = new Group(p);
        g.setTranslateX(dx);
        g.setTranslateY(dy);
        return g;
    }

    private Node drifting(Node n) {
        TranslateTransition t = new TranslateTransition(Duration.seconds(3.5), n);
        t.setFromX(n.getTranslateX() - 2.5);
        t.setToX(n.getTranslateX() + 2.5);
        t.setAutoReverse(true);
        t.setCycleCount(Animation.INDEFINITE);
        t.setInterpolator(Interpolator.EASE_BOTH);
        animations.add(t);
        return n;
    }

    private Node fogLine(double y, int i) {
        Line l = new Line(14 + i * 3, y, 48 - i * 2, y);
        l.setStroke(Color.web("#aebbd0"));
        l.setStrokeWidth(3);
        l.setStrokeLineCap(StrokeLineCap.ROUND);
        TranslateTransition t = new TranslateTransition(Duration.seconds(2.4 + i * 0.5), l);
        t.setFromX(-3);
        t.setToX(4);
        t.setAutoReverse(true);
        t.setCycleCount(Animation.INDEFINITE);
        animations.add(t);
        return l;
    }

    private void precipitation(Paint cloudFill, int count, boolean snow) {
        for (int i = 0; i < count; i++) {
            double x = 32 + (i - (count - 1) / 2.0) * (count > 3 ? 7.5 : 10);
            Node drop;
            if (snow) {
                drop = new Circle(x, 46, 2.2, Color.web("#dcecff"));
            } else {
                Line l = new Line(x + 1, 43, x - 1, 49);
                l.setStroke(RAIN);
                l.setStrokeWidth(2.8);
                l.setStrokeLineCap(StrokeLineCap.ROUND);
                drop = l;
            }
            // Ruhebild: Tropfen versetzt sichtbar, auch ohne Animation
            drop.setTranslateY(i % 2 == 0 ? 3 : 8);
            double millis = snow ? 1900 : 850;
            Timeline t = new Timeline(
                    new KeyFrame(Duration.ZERO, new KeyValue(drop.translateYProperty(), -4),
                            new KeyValue(drop.opacityProperty(), 0)),
                    new KeyFrame(Duration.millis(millis * 0.25), new KeyValue(drop.opacityProperty(), 1)),
                    new KeyFrame(Duration.millis(millis * 0.75), new KeyValue(drop.opacityProperty(), 1)),
                    new KeyFrame(Duration.millis(millis), new KeyValue(drop.translateYProperty(), 14),
                            new KeyValue(drop.opacityProperty(), 0)));
            t.setCycleCount(Animation.INDEFINITE);
            t.setDelay(Duration.millis(i * millis / count * 1.7 % millis));
            animations.add(t);
            art.getChildren().add(drop);
        }
        art.getChildren().add(cloud(cloudFill, 0, -5));
    }

    private Node bolt() {
        Polygon p = new Polygon(34, 36, 26, 49, 32, 49, 29, 61, 41, 45, 34, 45, 38, 36);
        p.setFill(SUN);
        Timeline t = new Timeline(
                new KeyFrame(Duration.ZERO, new KeyValue(p.opacityProperty(), 1)),
                new KeyFrame(Duration.millis(1500), new KeyValue(p.opacityProperty(), 1)),
                new KeyFrame(Duration.millis(1580), new KeyValue(p.opacityProperty(), 0.15)),
                new KeyFrame(Duration.millis(1660), new KeyValue(p.opacityProperty(), 1)),
                new KeyFrame(Duration.millis(1740), new KeyValue(p.opacityProperty(), 0.3)),
                new KeyFrame(Duration.millis(1900), new KeyValue(p.opacityProperty(), 1)));
        t.setCycleCount(Animation.INDEFINITE);
        animations.add(t);
        return p;
    }
}
