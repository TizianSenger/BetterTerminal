package dev.gimbal.home;

import dev.gimbal.ext.AppContext;
import dev.gimbal.ui.Ui;
import dev.gimbal.weather.HourlyChart;
import dev.gimbal.weather.PlacePicker;
import dev.gimbal.weather.SkyCanvas;
import dev.gimbal.weather.WeatherData;
import dev.gimbal.weather.WeatherIcon;
import dev.gimbal.weather.WeatherKind;
import dev.gimbal.weather.WeatherService;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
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

/** Die drei Wetter-Widgets: aktuell, Stundenverlauf, Woche. */
final class WeatherWidgets {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private WeatherWidgets() {}

    static Region now(AppContext app) { return new Panel(app, View.NOW); }
    static Region hours(AppContext app) { return new Panel(app, View.HOURS); }
    static Region week(AppContext app) { return new Panel(app, View.WEEK); }

    private enum View { NOW, HOURS, WEEK }

    private static final class Panel extends StackPane {
        private final AppContext app;
        private final View view;
        private final ChangeListener<Object> listener = (o, a, b) -> rebuild();
        private Runnable unsubscribe = () -> {};
        private String shown = "";

        Panel(AppContext app, View view) {
            this.app = app;
            this.view = view;
            getStyleClass().add("widget-body");
            // Nur zuhoeren, solange das Widget sichtbar ist, sonst blieben alte im Speicher.
            sceneProperty().addListener((o, before, now) -> {
                if (before == null && now != null) attach();
                else if (now == null) detach();
            });
            if (view == View.WEEK) {
                widthProperty().addListener((o, a, b) -> {
                    if (wide(a.doubleValue()) != wide(b.doubleValue())) rebuild();
                });
            }
        }

        private static boolean wide(double w) { return w > 430; }

        private void attach() {
            app.weather.dataProperty().addListener(listener);
            app.weather.errorProperty().addListener(listener);
            app.themes.currentProperty().addListener(listener);
            unsubscribe = app.settings.onChange(s -> {
                app.weather.refresh(s.weather);
                if (!(s.weather.city + s.weather.fahrenheit).equals(shown)) rebuild();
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
            shown = app.prefs().weather.city + app.prefs().weather.fahrenheit;
            WeatherData data = app.weather.dataProperty().get();
            getStyleClass().remove("flush");
            if (app.prefs().weather.city.isBlank()) {
                getChildren().setAll(view == View.NOW ? chooser() : message("No location chosen yet."));
            } else if (data == null && !app.weather.errorProperty().get().isEmpty()) {
                VBox box = new VBox(8, message(app.weather.errorProperty().get()),
                        Ui.button("Try again", null, () -> app.weather.refresh(app.prefs().weather)));
                getChildren().setAll(box);
            } else if (data == null) {
                getChildren().setAll(message("Loading weather …"));
            } else {
                boolean f = app.prefs().weather.fahrenheit;
                getChildren().setAll(switch (view) {
                    case NOW -> {
                        getStyleClass().add("flush");
                        yield now(data, f);
                    }
                    case HOURS -> new HourlyChart(data.hours(), f, app.themes.current());
                    case WEEK -> wide(getWidth()) ? columns(data, f) : rows(data, f);
                });
            }
        }

        private Node chooser() {
            VBox box = new VBox(8, Ui.label("Weather", "widget-title"),
                    Ui.label("Choose a location. The data comes from open-meteo.com.", "muted", "wrap"), new PlacePicker(app));
            javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(box);
            scroll.setFitToWidth(true);
            return scroll;
        }

        private static Label message(String text) {
            Label l = Ui.label(text, "muted", "wrap");
            setAlignment(l, Pos.CENTER_LEFT);
            return l;
        }

        private Node now(WeatherData d, boolean f) {
            WeatherData.Current c = d.current();
            WeatherData.Day today = d.days().get(0);
            SkyCanvas sky = new SkyCanvas();
            sky.show(c.kind(), c.day());
            VBox main = new VBox(Ui.label(d.city(), "sky-city"),
                    Ui.label(WeatherService.format(c.temperature(), f), "sky-temperature"),
                    Ui.label(WeatherKind.describe(c.code()), "sky-condition"));
            main.setMinWidth(USE_PREF_SIZE);
            main.setAlignment(Pos.CENTER_LEFT);
            VBox facts = new VBox(5,
                    fact("Today", WeatherService.format(today.min(), f) + " to " + WeatherService.format(today.max(), f)),
                    fact("Feels like", WeatherService.format(c.feelsLike(), f)),
                    fact("Humidity", c.humidity() + " %"),
                    fact("Wind", Math.round(c.windKmh()) + " km/h"),
                    fact("Sun", TIME.format(today.sunrise()) + " to " + TIME.format(today.sunset())));
            facts.setAlignment(Pos.CENTER_LEFT);
            facts.setMinWidth(USE_PREF_SIZE);
            WeatherIcon icon = new WeatherIcon(c.kind(), c.day(), 92, true);
            HBox row = new HBox(28, main, Ui.spacer(), facts, icon);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("sky-content");
            row.setMinWidth(0);
            facts.visibleProperty().bind(widthProperty().greaterThan(440));
            facts.managedProperty().bind(facts.visibleProperty());
            icon.visibleProperty().bind(widthProperty().greaterThan(260));
            icon.managedProperty().bind(icon.visibleProperty());
            return new StackPane(sky, row);
        }

        private static Node fact(String name, String value) {
            Label n = Ui.label(name, "sky-name");
            n.setMinWidth(62);
            return new HBox(n, Ui.label(value, "sky-value"));
        }

        private static List<WeatherData.Day> upcoming(WeatherData d) {
            LocalDate today = d.current().time().toLocalDate();
            return d.days().stream().filter(x -> x.date().isAfter(today)).limit(7).toList();
        }

        private static String dayName(WeatherData.Day day) {
            return day.date().getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
        }

        private Node columns(WeatherData d, boolean f) {
            HBox row = new HBox();
            for (WeatherData.Day day : upcoming(d)) {
                WeatherIcon icon = new WeatherIcon(day.kind(), true, 46, false);
                HBox temps = new HBox(6, Ui.label(WeatherService.format(day.max(), f), "day-max"),
                        Ui.label(WeatherService.format(day.min(), f), "muted"));
                temps.setAlignment(Pos.BASELINE_CENTER);
                VBox col = new VBox(6, Ui.label(dayName(day), "muted"), icon, temps, Ui.label(day.rainChance() + " %", "rain"));
                col.setAlignment(Pos.CENTER);
                col.setMinWidth(0);
                col.setPrefWidth(10);
                HBox.setHgrow(col, Priority.ALWAYS);
                Tooltip.install(col, Ui.tooltip(WeatherKind.describe(day.code()) + ", rain " + day.rainChance() + " %"));
                col.setOnMouseEntered(e -> icon.play(true));
                col.setOnMouseExited(e -> icon.play(false));
                row.getChildren().add(col);
            }
            return row;
        }

        private Node rows(WeatherData d, boolean f) {
            VBox list = new VBox();
            for (WeatherData.Day day : upcoming(d)) {
                Label name = Ui.label(dayName(day));
                name.setMinWidth(28);
                HBox line = new HBox(8, name, new WeatherIcon(day.kind(), true, 24, false), Ui.spacer(),
                        Ui.label(day.rainChance() + " %", "rain"), Ui.label(WeatherService.format(day.max(), f), "day-max-small"),
                        Ui.label(WeatherService.format(day.min(), f), "muted"));
                line.setAlignment(Pos.CENTER_LEFT);
                VBox.setVgrow(line, Priority.ALWAYS);
                list.getChildren().add(line);
            }
            return list;
        }
    }
}
