package dev.nox.weather;

import dev.nox.ui.Ui;
import javafx.animation.AnimationTimer;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Rectangle;

import java.util.Random;

/** Animierter Himmel hinter dem aktuellen Wetter: Wolken, Regen, Schnee, Sterne, Sonnenschein. */
public final class SkyCanvas extends Region {
    private static final double FRAME_NS = 1e9 / 30; // 30 Bilder pro Sekunde reichen und schonen den Akku

    private final Canvas canvas = new Canvas();
    private final double[][] particles;
    private final double[][] clouds;
    private WeatherKind kind = WeatherKind.CLOUDY;
    private boolean day = true;
    private double time;
    private long last;

    private final AnimationTimer timer = new AnimationTimer() {
        @Override
        public void handle(long now) {
            if (now - last < FRAME_NS) return;
            double dt = last == 0 ? 0 : Math.min(0.1, (now - last) / 1e9);
            last = now;
            boolean focused = getScene() != null && getScene().getWindow() != null && getScene().getWindow().isFocused();
            if (!focused || !Ui.animations()) return;
            time += dt;
            draw();
        }
    };

    public SkyCanvas() {
        Random rnd = new Random(7);
        particles = new double[170][];
        for (int i = 0; i < particles.length; i++) {
            particles[i] = new double[]{rnd.nextDouble(), rnd.nextDouble(), 0.5 + rnd.nextDouble() * 0.5};
        }
        clouds = new double[7][];
        for (int i = 0; i < clouds.length; i++) {
            clouds[i] = new double[]{rnd.nextDouble(), rnd.nextDouble() * 0.55, 0.6 + rnd.nextDouble() * 0.8};
        }
        getChildren().add(canvas);
        Rectangle clip = new Rectangle();
        clip.setArcWidth(36);
        clip.setArcHeight(36);
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);
        sceneProperty().addListener((o, a, s) -> {
            if (s != null) timer.start();
            else timer.stop();
        });
    }

    public void show(WeatherKind kind, boolean day) {
        this.kind = kind;
        this.day = day;
        draw();
    }

    @Override
    protected void layoutChildren() {
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        draw();
    }

    /** Die Verlaeufe sind dunkel genug, dass weisse Schrift ueberall lesbar bleibt. */
    private String[] colors() {
        if (!day) {
            return switch (kind) {
                case CLEAR, PARTLY_CLOUDY -> new String[]{"#11163a", "#3a3a78"};
                case THUNDER -> new String[]{"#0e1020", "#35305a"};
                default -> new String[]{"#161b2e", "#374260"};
            };
        }
        return switch (kind) {
            case CLEAR -> new String[]{"#1c5fb0", "#3f86c9"};
            case PARTLY_CLOUDY -> new String[]{"#2c63a6", "#5483b4"};
            case CLOUDY, FOG -> new String[]{"#46566f", "#6b7b94"};
            case DRIZZLE, RAIN -> new String[]{"#2f415c", "#546b88"};
            case SNOW -> new String[]{"#4c6488", "#7188a8"};
            case THUNDER -> new String[]{"#23273f", "#4b4a70"};
        };
    }

    private void draw() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        if (w <= 0 || h <= 0) return;
        GraphicsContext g = canvas.getGraphicsContext2D();
        String[] c = colors();
        g.setFill(new LinearGradient(0, 0, 0.4, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web(c[0])), new Stop(1, Color.web(c[1]))));
        g.fillRect(0, 0, w, h);

        boolean open = kind == WeatherKind.CLEAR || kind == WeatherKind.PARTLY_CLOUDY;
        if (open && day) sunshine(g, w, h);
        if (open && !day) stars(g, w, h);
        if (kind != WeatherKind.CLEAR) drawClouds(g, w, h);
        switch (kind) {
            case DRIZZLE -> rain(g, w, h, 60, 0.7);
            case RAIN -> rain(g, w, h, 150, 1);
            case THUNDER -> {
                rain(g, w, h, 170, 1.15);
                lightning(g, w, h);
            }
            case SNOW -> snow(g, w, h);
            default -> { }
        }
    }

    private void sunshine(GraphicsContext g, double w, double h) {
        double x = w * 0.82;
        double y = h * 0.16;
        double r = h * (0.95 + 0.04 * Math.sin(time * 0.8));
        g.setFill(new RadialGradient(0, 0, x, y, r, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#ffe9a8", 0.5)), new Stop(0.35, Color.web("#ffd27a", 0.16)),
                new Stop(1, Color.web("#ffd27a", 0))));
        g.fillRect(0, 0, w, h);
    }

    private void stars(GraphicsContext g, double w, double h) {
        for (int i = 0; i < 80; i++) {
            double[] p = particles[i];
            g.setGlobalAlpha(0.25 + 0.6 * Math.abs(Math.sin(time * p[2] + i)));
            g.setFill(Color.WHITE);
            double s = 0.8 + p[2];
            g.fillOval(p[0] * w, p[1] * h * 0.9, s, s);
        }
        g.setGlobalAlpha(1);
    }

    private void drawClouds(GraphicsContext g, double w, double h) {
        double alpha = kind == WeatherKind.PARTLY_CLOUDY ? 0.10 : 0.13;
        for (double[] c : clouds) {
            double cw = 260 * c[2];
            double span = w + cw * 2;
            double x = (c[0] * span + time * 9 * c[2]) % span - cw;
            double y = c[1] * h - 20;
            g.setFill(new RadialGradient(0, 0, 0.5, 0.5, 0.5, true, CycleMethod.NO_CYCLE,
                    new Stop(0, Color.gray(1, alpha)), new Stop(0.6, Color.gray(1, alpha * 0.6)), new Stop(1, Color.gray(1, 0))));
            g.fillOval(x, y, cw, cw * 0.42);
            g.fillOval(x + cw * 0.28, y - cw * 0.12, cw * 0.6, cw * 0.42);
        }
    }

    private void rain(GraphicsContext g, double w, double h, int count, double speed) {
        g.setStroke(Color.web("#cfe6ff"));
        g.setLineWidth(1.1);
        for (int i = 0; i < count; i++) {
            double[] p = particles[i];
            double y = (p[1] + time * speed * (0.9 + p[2] * 0.9)) % 1.1 * h - 10;
            double x = (p[0] * 1.1 * w - y * 0.12 + w) % (w * 1.05);
            g.setGlobalAlpha(0.14 + 0.26 * p[2]);
            g.strokeLine(x, y, x - 1.7 * p[2], y + 14 * p[2]);
        }
        g.setGlobalAlpha(1);
    }

    private void snow(GraphicsContext g, double w, double h) {
        g.setFill(Color.WHITE);
        for (int i = 0; i < 110; i++) {
            double[] p = particles[i];
            double y = (p[1] + time * 0.07 * (0.6 + p[2])) % 1.05 * h - 5;
            double x = p[0] * w + Math.sin(time * p[2] + i) * 14;
            double s = 1.5 + 3 * (p[2] - 0.4);
            g.setGlobalAlpha(0.3 + 0.5 * (p[2] - 0.4));
            g.fillOval(x, y, s, s);
        }
        g.setGlobalAlpha(1);
    }

    /** Sanftes Aufleuchten hoechstens alle sieben Sekunden, kein Stroboskop. */
    private void lightning(GraphicsContext g, double w, double h) {
        double t = time % 7;
        if (t > 0.6) return;
        g.setFill(Color.web("#cfd4ff", 0.28 * (1 - t / 0.6)));
        g.fillRect(0, 0, w, h);
    }
}
