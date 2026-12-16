package dev.nox.weather;

import dev.nox.theme.Theme;
import dev.nox.weather.WeatherData.Hour;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.List;

/**
 * Temperatur der naechsten 24 Stunden als Linie, darunter die Regenwahrscheinlichkeit als eigenes
 * kleines Diagramm. Beide teilen sich nur die Zeitachse. Mit der Maus gibt es die Werte je Stunde.
 */
public final class HourlyChart extends Region {
    private static final double LEFT = 12;
    private static final double RIGHT = 16;
    private static final double TOP = 30;
    private static final double RAIN_H = 26;
    private static final double AXIS_H = 22;
    private static final double GAP = 24;

    private final Canvas canvas = new Canvas();
    private final Theme theme;
    private final List<Hour> hours;
    private final boolean fahrenheit;
    private int hover = -1;

    public HourlyChart(List<Hour> hours, boolean fahrenheit, Theme theme) {
        this.hours = hours;
        this.fahrenheit = fahrenheit;
        this.theme = theme;
        getChildren().add(canvas);
        setPrefHeight(210);
        setMinHeight(210);
        setAccessibleText(summary());
        setOnMouseMoved(e -> {
            int i = (int) Math.round((e.getX() - LEFT) / step());
            hover = Math.max(0, Math.min(hours.size() - 1, i));
            draw();
        });
        setOnMouseExited(e -> {
            hover = -1;
            draw();
        });
    }

    private String summary() {
        StringBuilder s = new StringBuilder("Temperatur und Regenwahrscheinlichkeit je Stunde: ");
        for (Hour h : hours) {
            s.append(h.time().getHour()).append(" Uhr ").append(WeatherService.format(h.temperature(), fahrenheit))
                    .append(", ").append(h.rainChance()).append(" Prozent; ");
        }
        return s.toString();
    }

    @Override
    protected void layoutChildren() {
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        draw();
    }

    private double step() {
        return (getWidth() - LEFT - RIGHT) / Math.max(1, hours.size() - 1);
    }

    private double x(int i) {
        return LEFT + i * step();
    }

    private void draw() {
        double w = getWidth();
        double h = getHeight();
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.clearRect(0, 0, w, h);
        if (hours.size() < 2 || w <= 0) return;

        double plotBottom = h - AXIS_H - RAIN_H - GAP;
        double min = hours.stream().mapToDouble(Hour::temperature).min().orElse(0);
        double max = hours.stream().mapToDouble(Hour::temperature).max().orElse(1);
        double pad = Math.max(1, (max - min) * 0.15);
        double lo = min - pad;
        double hi = max + pad;
        double[] xs = new double[hours.size()];
        double[] ys = new double[hours.size()];
        for (int i = 0; i < xs.length; i++) {
            xs[i] = x(i);
            ys[i] = plotBottom - (hours.get(i).temperature() - lo) / (hi - lo) * (plotBottom - TOP);
        }

        Color accent = Color.web(theme.accent());
        Color muted = Color.web(theme.muted());
        Color grid = Color.web(theme.border());
        double rainBottom = h - AXIS_H;

        g.setStroke(grid);
        g.setLineWidth(1);
        g.strokeLine(LEFT, Math.round(plotBottom) + 0.5, w - RIGHT, Math.round(plotBottom) + 0.5);
        g.strokeLine(LEFT, Math.round(rainBottom) + 0.5, w - RIGHT, Math.round(rainBottom) + 0.5);

        // Flaeche und Linie
        g.beginPath();
        g.moveTo(xs[0], plotBottom);
        for (int i = 0; i < xs.length; i++) g.lineTo(xs[i], ys[i]);
        g.lineTo(xs[xs.length - 1], plotBottom);
        g.closePath();
        g.setFill(new LinearGradient(0, TOP, 0, plotBottom, false, CycleMethod.NO_CYCLE,
                new Stop(0, accent.deriveColor(0, 1, 1, 0.28)), new Stop(1, accent.deriveColor(0, 1, 1, 0.02))));
        g.fill();
        g.setStroke(accent);
        g.setLineWidth(2);
        g.setLineCap(StrokeLineCap.ROUND);
        g.setLineJoin(StrokeLineJoin.ROUND);
        g.strokePolyline(xs, ys, xs.length);

        // Regen
        double barW = Math.max(2, step() - 3);
        g.setFill(Color.web(theme.info()));
        for (int i = 0; i < xs.length; i++) {
            double bh = hours.get(i).rainChance() / 100.0 * RAIN_H;
            if (bh < 0.5) continue;
            double bx = Math.max(LEFT, xs[i] - barW / 2);
            g.fillRoundRect(bx, rainBottom - bh, Math.min(barW, w - RIGHT - bx), bh, 4, 4);
        }

        // Beschriftung: nur Hoechst- und Tiefstwert, Uhrzeiten alle drei Stunden
        g.setFont(Font.font("Segoe UI", 11));
        g.setTextBaseline(VPos.CENTER);
        g.setFill(muted);
        g.setTextAlign(TextAlignment.LEFT);
        g.fillText("Regenwahrscheinlichkeit", LEFT, rainBottom - RAIN_H - 9);
        g.setTextAlign(TextAlignment.CENTER);
        for (int i = 0; i < xs.length; i += 3) {
            if (i == 0) g.setTextAlign(TextAlignment.LEFT);
            else if (i == xs.length - 1) g.setTextAlign(TextAlignment.RIGHT);
            else g.setTextAlign(TextAlignment.CENTER);
            String label = i == 0 ? "Jetzt" : String.format("%02d:00", hours.get(i).time().getHour());
            g.fillText(label, i == 0 ? LEFT : i == xs.length - 1 ? w - RIGHT : xs[i], h - AXIS_H / 2);
        }
        if (hover < 0) {
            extreme(g, xs, ys, index(max), w);
            if (max - min > 0.5) extreme(g, xs, ys, index(min), w);
        } else {
            hoverLayer(g, xs, ys, w, rainBottom);
        }
    }

    private int index(double value) {
        for (int i = 0; i < hours.size(); i++) if (hours.get(i).temperature() == value) return i;
        return 0;
    }

    private void extreme(GraphicsContext g, double[] xs, double[] ys, int i, double w) {
        dot(g, xs[i], ys[i]);
        g.setFill(Color.web(theme.text()));
        g.setFont(Font.font("Segoe UI", FontWeight.BOLD, 12));
        g.setTextAlign(TextAlignment.CENTER);
        double tx = Math.max(LEFT + 12, Math.min(w - RIGHT - 12, xs[i]));
        g.fillText(WeatherService.format(hours.get(i).temperature(), fahrenheit), tx, ys[i] - 14);
    }

    private void dot(GraphicsContext g, double x, double y) {
        g.setFill(Color.web(theme.surface()));
        g.fillOval(x - 6, y - 6, 12, 12);
        g.setFill(Color.web(theme.accent()));
        g.fillOval(x - 4, y - 4, 8, 8);
    }

    private void hoverLayer(GraphicsContext g, double[] xs, double[] ys, double w, double bottom) {
        Hour h = hours.get(hover);
        g.setStroke(Color.web(theme.muted()));
        g.setLineWidth(1);
        g.strokeLine(xs[hover], TOP - 4, xs[hover], bottom);
        dot(g, xs[hover], ys[hover]);
        String text = String.format("%02d:00   %s   %s   %d %% Regen", h.time().getHour(),
                WeatherService.format(h.temperature(), fahrenheit), WeatherKind.describe(h.code()), h.rainChance());
        double tw = text.length() * 6.3 + 20;
        double tx = Math.max(LEFT, Math.min(w - RIGHT - tw, xs[hover] - tw / 2));
        g.setFill(Color.web(theme.raised()));
        g.fillRoundRect(tx, 0, tw, 24, 10, 10);
        g.setStroke(Color.web(theme.border()));
        g.strokeRoundRect(tx + 0.5, 0.5, tw - 1, 23, 10, 10);
        g.setFill(Color.web(theme.text()));
        g.setFont(Font.font("Segoe UI", 12));
        g.setTextAlign(TextAlignment.CENTER);
        g.fillText(text, tx + tw / 2, 12);
    }
}
