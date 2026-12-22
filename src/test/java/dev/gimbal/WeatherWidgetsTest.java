package dev.gimbal;

import com.fasterxml.jackson.databind.JsonNode;
import dev.gimbal.core.Json;
import dev.gimbal.core.Settings;
import dev.gimbal.weather.WeatherData;
import dev.gimbal.weather.WeatherService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Die Wetter-Widgets mit Daten, ohne Netz: Die Vorhersage wird dem Dienst direkt gegeben, als haette er sie gerade
 * geladen. Jetzt, Stunden und Woche (breit als Spalten, schmal als Zeilen), dazu die Meldung ohne Netz.
 */
class WeatherWidgetsTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp app;

    @BeforeAll
    static void start() throws Exception {
        app = TestApp.start(dir, "{\"version\":6}");
    }

    @AfterAll
    static void stop() throws Exception {
        app.close();
    }

    private static Object field(String name) throws Exception {
        Field f = WeatherService.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(app.app.weather);
    }

    private static void set(String name, Object value) throws Exception {
        Field f = WeatherService.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(app.app.weather, value);
    }

    /** Eine Vorhersage ab jetzt fuer acht Tage. */
    private static WeatherData forecast() throws Exception {
        LocalDate today = LocalDate.now();
        LocalDateTime now = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0);
        List<String> days = new ArrayList<>(), codes = new ArrayList<>(), max = new ArrayList<>(), min = new ArrayList<>(),
                rise = new ArrayList<>(), set = new ArrayList<>(), rain = new ArrayList<>();
        int[] kinds = {0, 3, 45, 61, 71, 95, 80, 2};
        for (int i = 0; i < 8; i++) {
            days.add("\"" + today.plusDays(i) + "\"");
            codes.add(String.valueOf(kinds[i]));
            max.add(String.valueOf(5 + i));
            min.add(String.valueOf(-2 + i));
            rise.add("\"" + today.plusDays(i) + "T08:00\"");
            set.add("\"" + today.plusDays(i) + "T16:30\"");
            rain.add(String.valueOf(i * 10));
        }
        List<String> hours = new ArrayList<>(), temps = new ArrayList<>(), chances = new ArrayList<>(), hourCodes = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            hours.add("\"" + now.plusHours(i).toString().substring(0, 16) + "\"");
            temps.add(String.valueOf(3 + Math.sin(i / 3.0) * 4));
            chances.add(String.valueOf(i * 3 % 100));
            hourCodes.add(String.valueOf(kinds[i % kinds.length]));
        }
        String json = "{\"current\":{\"time\":\"" + now.toString().substring(0, 16) + "\",\"temperature_2m\":4.2,\"apparent_temperature\":1.5,"
                + "\"relative_humidity_2m\":80,\"is_day\":1,\"weather_code\":61,\"wind_speed_10m\":12},"
                + "\"hourly\":{\"time\":" + hours + ",\"temperature_2m\":" + temps + ",\"precipitation_probability\":" + chances
                + ",\"weather_code\":" + hourCodes + "},"
                + "\"daily\":{\"time\":" + days + ",\"weather_code\":" + codes + ",\"temperature_2m_max\":" + max
                + ",\"temperature_2m_min\":" + min + ",\"sunrise\":" + rise + ",\"sunset\":" + set
                + ",\"precipitation_probability_max\":" + rain + "}}";
        Method parse = WeatherService.class.getDeclaredMethod("parse", String.class, JsonNode.class);
        parse.setAccessible(true);
        return (WeatherData) parse.invoke(null, "Hamburg", Json.MAPPER.readTree(json));
    }

    @Test
    void everyWeatherWidgetWithData() throws Exception {
        WeatherData data = forecast();
        Fx.run(() -> {
            // Als waere gerade geladen: kein Abruf aus dem Netz
            set("loadedFor", "Hamburg@53.55,10.0");
            set("loadedAt", System.currentTimeMillis());
            set("dataFor", "Hamburg@53.55,10.0");
            app.app.settings.update(s -> {
                s.weather.city = "Hamburg";
                s.weather.latitude = 53.55;
                s.weather.longitude = 10.0;
                s.home.tiles = new ArrayList<>(List.of(new Settings.Tile("weather", 4, 2), new Settings.Tile("hours", 4, 2),
                        new Settings.Tile("week", 6, 2), new Settings.Tile("week", 2, 3)));
            });
            ((javafx.beans.property.ReadOnlyObjectWrapper<WeatherData>) field("data")).set(data);
        });
        app.reset();
        Fx.run(() -> {
            dev.gimbal.ui.GimbalTab old = app.active();
            app.app.commands.run("settings.open");
            app.window.closeTab(old);
            app.app.commands.run("home.open");
        });
        Fx.await("Wetter zu sehen", 10, () -> TestApp.text(app.active().content()).contains("Hamburg")
                || TestApp.text(app.active().content()).contains("4°"));
        String text = Fx.get(() -> TestApp.text(app.active().content()));
        String tomorrow = LocalDate.now().plusDays(1).getDayOfWeek().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH);
        assertTrue(text.contains(tomorrow), "Wochentage: " + text);
        assertTrue(text.contains("70 %"), "Regen: " + text);
        // Ueber die Tage fahren laesst die Symbole spielen
        Fx.run(() -> app.active().content().lookupAll(".widget VBox").forEach(n -> {
            if (n.getOnMouseEntered() != null) {
                n.getOnMouseEntered().handle(null);
                n.getOnMouseExited().handle(null);
            }
        }));
        // Ohne Netz und ohne Daten: Meldung mit "Try again"
        Fx.run(() -> {
            ((javafx.beans.property.ReadOnlyObjectWrapper<WeatherData>) field("data")).set(null);
            ((javafx.beans.property.ReadOnlyStringWrapper) field("error")).set("Weather not reachable. Are you online?");
        });
        Fx.await("Meldung", 10, () -> TestApp.text(app.active().content()).contains("Weather not reachable"));
        assertTrue(Fx.get(() -> app.active().content().lookupAll(".button").stream()
                .anyMatch(b -> b instanceof javafx.scene.control.Button x && "Try again".equals(x.getText()))));
        Fx.run(() -> app.app.settings.update(s -> {
            s.weather.city = "";
            s.home.tiles = null;
        }));
        TestApp.assertNoErrors();
    }
}
