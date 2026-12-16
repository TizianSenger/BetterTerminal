package dev.gimbal.weather;

import dev.gimbal.Fx;
import dev.gimbal.core.SettingsStore;
import dev.gimbal.theme.Theme;
import dev.gimbal.theme.ThemeManager;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Zeichnet Icons, Himmel und Stundenkurve fuer jede Wetterlage, damit kein Pfad beim Zeichnen wirft. */
class WeatherViewTest {
    @BeforeAll
    static void fx() {
        Fx.start();
    }

    @Test
    void describesEveryCode() {
        for (int code = 0; code <= 100; code++) {
            assertFalse(WeatherKind.describe(code).isBlank());
            assertNotNull(WeatherKind.ofCode(code));
        }
        assertEquals("Light rain", WeatherKind.describe(61));
        assertEquals(WeatherKind.THUNDER, WeatherKind.ofCode(99));
        assertEquals(WeatherKind.CLOUDY, WeatherKind.ofCode(3));
    }

    @Test
    void drawsEveryIconAndSky() throws Exception {
        Fx.run(() -> {
            for (WeatherKind kind : WeatherKind.values()) {
                for (boolean day : new boolean[]{true, false}) {
                    WeatherIcon icon = new WeatherIcon(kind, day, 64, true);
                    SkyCanvas sky = new SkyCanvas();
                    sky.show(kind, day);
                    StackPane root = new StackPane(sky, icon);
                    new Scene(root, 320, 200);
                    root.applyCss();
                    root.layout();
                    icon.play(true);
                    icon.play(false);
                    assertFalse(icon.getChildrenUnmodifiable().isEmpty(), kind + " ohne Icon");
                    root.snapshot(null, null);
                }
            }
        });
    }

    @Test
    void drawsHourlyChartWithHover(@TempDir Path dir) throws Exception {
        Theme theme = new ThemeManager(new SettingsStore(dir.resolve("s.json")), dir).current();
        List<WeatherData.Hour> hours = new ArrayList<>();
        LocalDateTime start = LocalDateTime.of(2026, 12, 16, 8, 0);
        for (int i = 0; i < 24; i++) hours.add(new WeatherData.Hour(start.plusHours(i), i % 2 == 0 ? 61 : 3, -3 + i * 0.7, i * 4));
        Fx.run(() -> {
            HourlyChart chart = new HourlyChart(hours, false, theme);
            StackPane root = new StackPane(chart);
            new Scene(root, 640, 210);
            root.applyCss();
            root.layout();
            assertTrue(chart.getAccessibleText().startsWith("Temperature and chance of rain per hour: 8:00 -3°"));
            Event.fireEvent(chart, mouse(MouseEvent.MOUSE_MOVED, 300));
            Event.fireEvent(chart, mouse(MouseEvent.MOUSE_MOVED, 5000));
            Event.fireEvent(chart, mouse(MouseEvent.MOUSE_EXITED, 0));
            root.snapshot(null, null);
            new HourlyChart(hours.subList(0, 1), true, theme).resize(200, 210);
        });
    }

    private static MouseEvent mouse(javafx.event.EventType<MouseEvent> type, double x) {
        return new MouseEvent(type, x, 50, x, 50, MouseButton.NONE, 0,
                false, false, false, false, false, false, false, false, false, false, null);
    }
}
