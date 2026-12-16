package dev.nox.home;

import dev.nox.ext.AppContext;
import dev.nox.ui.Ui;
import dev.nox.weather.HourlyChart;
import dev.nox.weather.PlacePicker;
import dev.nox.weather.SkyCanvas;
import dev.nox.weather.WeatherData;
import dev.nox.weather.WeatherIcon;
import dev.nox.weather.WeatherKind;
import dev.nox.weather.WeatherService;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;

/** Wetter auf der Startseite: aktuelles Wetter, Stundenverlauf und die naechsten sieben Tage. */
public final class WeatherPanel extends VBox {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final AppContext app;
    private final ChangeListener<Object> listener = (o, a, b) -> rebuild();
    private Runnable unsubscribe = () -> {};
    private String shownUnit = "";

    public WeatherPanel(AppContext app) {
        super(16);
        this.app = app;
        // Nur zuhoeren, solange die Startseite sichtbar ist, sonst blieben alte Panels im Speicher.
        sceneProperty().addListener((o, before, now) -> {
            if (before == null && now != null) attach();
            else if (now == null) detach();
        });
    }

    private void attach() {
        app.weather.dataProperty().addListener(listener);
        app.weather.errorProperty().addListener(listener);
        app.themes.currentProperty().addListener(listener);
        unsubscribe = app.settings.onChange(s -> {
            app.weather.refresh(s.weather);
            if (!(s.weather.city + s.weather.fahrenheit).equals(shownUnit)) rebuild();
        });
        app.weather.refresh(app.prefs().weather);
        rebuild();
    }

    private void detach() {
        app.weather.dataProperty().removeListener(listener);
        app.weather.errorProperty().removeListener(listener);
        app.themes.currentProperty().removeListener(listener);
        unsubscribe.run();
    }

    private void rebuild() {
        shownUnit = app.prefs().weather.city + app.prefs().weather.fahrenheit;
        WeatherData data = app.weather.dataProperty().get();
        if (app.prefs().weather.city.isBlank()) {
            getChildren().setAll(card(Ui.label("Wetter", "card-title"),
                    Ui.label("Wähle deinen Ort, dann siehst du hier das Wetter von heute und der nächsten sieben Tage. "
                            + "Die Daten kommen von open-meteo.com.", "muted", "wrap"),
                    new PlacePicker(app)));
        } else if (!app.weather.errorProperty().get().isEmpty()) {
            getChildren().setAll(card(Ui.label("Wetter", "card-title"), Ui.label(app.weather.errorProperty().get(), "muted", "wrap"),
                    Ui.button("Erneut versuchen", "fth-refresh-cw", () -> app.weather.refresh(app.prefs().weather))));
        } else if (data == null) {
            ProgressIndicator p = new ProgressIndicator();
            p.setMaxSize(32, 32);
            VBox loading = card(p);
            loading.setAlignment(Pos.CENTER);
            loading.setMinHeight(200);
            getChildren().setAll(loading);
        } else {
            boolean f = app.prefs().weather.fahrenheit;
            VBox chart = card(Ui.label("Temperatur, nächste 24 Stunden", "card-title"),
                    new HourlyChart(data.hours(), f, app.themes.current()));
            Node hero = hero(data, f);
            Node week = week(data, f);
            getChildren().setAll(hero, chart, week, Ui.label("Wetterdaten: Open-Meteo.com (CC BY 4.0)", "muted", "small"));
            Ui.reveal(hero, 14, 0);
            Ui.reveal(chart, 14, 70);
            Ui.reveal(week, 14, 140);
        }
    }

    private static VBox card(Node... content) {
        VBox v = new VBox(12, content);
        v.getStyleClass().add("card");
        return v;
    }

    private Node hero(WeatherData d, boolean f) {
        WeatherData.Current c = d.current();
        WeatherData.Day today = d.days().get(0);
        SkyCanvas sky = new SkyCanvas();
        sky.show(c.kind(), c.day());

        VBox left = new VBox(2,
                iconLabel(d.city(), "fth-map-pin", "hero-city"),
                Ui.label(WeatherService.format(c.temperature(), f), "hero-temperature"),
                Ui.label(WeatherKind.describe(c.code()), "hero-condition"),
                Ui.label("Heute " + WeatherService.format(today.min(), f) + " bis " + WeatherService.format(today.max(), f),
                        "hero-detail"));
        VBox facts = new VBox(9,
                iconLabel("Gefühlt " + WeatherService.format(c.feelsLike(), f), "fth-thermometer", "hero-detail"),
                iconLabel("Luftfeuchte " + c.humidity() + " %", "fth-droplet", "hero-detail"),
                iconLabel("Wind " + Math.round(c.windKmh()) + " km/h", "fth-wind", "hero-detail"),
                iconLabel("Sonne " + TIME.format(today.sunrise()) + " bis " + TIME.format(today.sunset()), "fth-sunrise", "hero-detail"));
        facts.setAlignment(Pos.CENTER_LEFT);
        WeatherIcon icon = new WeatherIcon(c.kind(), c.day(), 136, true);
        HBox content = new HBox(36, left, Ui.spacer(), facts, icon);
        left.setMinWidth(USE_PREF_SIZE);
        facts.setMinWidth(USE_PREF_SIZE);
        content.setAlignment(Pos.CENTER_LEFT);
        content.getStyleClass().add("hero-content");
        StackPane hero = new StackPane(sky, content);
        hero.setMinHeight(204);
        hero.setMinWidth(0);
        // In schmalen Fenstern erst die Details, dann das Icon weglassen.
        facts.visibleProperty().bind(hero.widthProperty().greaterThan(620));
        facts.managedProperty().bind(facts.visibleProperty());
        icon.visibleProperty().bind(hero.widthProperty().greaterThan(400));
        icon.managedProperty().bind(icon.visibleProperty());
        return hero;
    }

    private static Label iconLabel(String text, String icon, String style) {
        Label l = Ui.label(text, style);
        l.setGraphic(Ui.icon(icon, "hero-icon"));
        l.setGraphicTextGap(9);
        return l;
    }

    private Node week(WeatherData d, boolean f) {
        LocalDate today = d.current().time().toLocalDate();
        List<WeatherData.Day> days = d.days().stream().filter(x -> x.date().isAfter(today)).limit(7).toList();
        double min = days.stream().mapToDouble(WeatherData.Day::min).min().orElse(0);
        double max = days.stream().mapToDouble(WeatherData.Day::max).max().orElse(1);
        HBox row = new HBox(10);
        for (WeatherData.Day day : days) {
            WeatherIcon icon = new WeatherIcon(day.kind(), true, 58, false);
            boolean tomorrow = day.date().equals(today.plusDays(1));
            String name = tomorrow ? "Morgen" : day.date().getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.GERMAN);
            HBox temps = new HBox(8, Ui.label(WeatherService.format(day.max(), f), "day-max"),
                    Ui.label(WeatherService.format(day.min(), f), "day-min", "muted"));
            temps.setAlignment(Pos.BASELINE_CENTER);
            Label rain = Ui.label(day.rainChance() + " %", "muted", "small");
            rain.setGraphic(Ui.icon("fth-droplet", "rain-icon"));
            VBox card = new VBox(8, Ui.label(name, "day-name"), icon, temps, new RangeBar(min, max, day.min(), day.max()), rain);
            card.setAlignment(Pos.CENTER);
            card.getStyleClass().addAll("card", "day-card");
            card.setMinWidth(62);
            card.setPrefWidth(120);
            HBox.setHgrow(card, Priority.ALWAYS);
            card.setMaxWidth(Double.MAX_VALUE);
            javafx.scene.control.Tooltip.install(card, Ui.tooltip(WeatherKind.describe(day.code())));
            card.setOnMouseEntered(e -> {
                icon.play(true);
                Ui.animate(card.translateYProperty(), -4, 180, null);
            });
            card.setOnMouseExited(e -> {
                icon.play(false);
                Ui.animate(card.translateYProperty(), 0, 180, null);
            });
            row.getChildren().add(card);
        }
        return new VBox(10, Ui.label("Die nächsten sieben Tage", "section-title"), row);
    }

    /** Lage von Tiefst- und Hoechstwert innerhalb der Woche. */
    private static final class RangeBar extends Region {
        private final Region fill = new Region();
        private final double from;
        private final double to;

        RangeBar(double weekMin, double weekMax, double min, double max) {
            double span = Math.max(1, weekMax - weekMin);
            from = (min - weekMin) / span;
            to = (max - weekMin) / span;
            getStyleClass().add("range-track");
            fill.getStyleClass().add("range-fill");
            getChildren().add(fill);
            setMinHeight(5);
            setPrefHeight(5);
            setMaxHeight(5);
        }

        @Override
        protected void layoutChildren() {
            double w = getWidth();
            fill.resizeRelocate(from * w, 0, Math.max(5, (to - from) * w), getHeight());
        }
    }
}
