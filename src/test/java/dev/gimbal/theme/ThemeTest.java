package dev.gimbal.theme;

import dev.gimbal.core.SettingsStore;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ThemeTest {
    private static double contrast(String a, String b) {
        double x = Theme.luminance(Color.web(a));
        double y = Theme.luminance(Color.web(b));
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    @Test
    void builtInThemesAreReadable(@TempDir Path dir) {
        ThemeManager m = new ThemeManager(new SettingsStore(dir.resolve("s.json")), dir);
        assertEquals(10, m.all().size());
        for (Theme t : m.all()) {
            for (String surface : new String[]{t.bg(), t.surface(), t.raised()}) {
                assertTrue(contrast(t.text(), surface) >= 7, t.name() + " Text");
                assertTrue(contrast(t.muted(), surface) >= 4, t.name() + " gedämpft auf " + surface + ": " + contrast(t.muted(), surface));
            }
            for (int i = 1; i < 7; i++) {
                assertTrue(contrast(t.ansi().get(i), t.bg()) >= 4.5, t.name() + " ANSI " + i + ": " + contrast(t.ansi().get(i), t.bg()));
            }
            for (String tone : new String[]{t.success(), t.warning(), t.danger(), t.info(), t.accent2(), t.accent()}) {
                assertTrue(contrast(tone, t.dark() ? "#11131a" : "#ffffff") >= 4.5, t.name() + " Git-Leiste " + tone);
            }
        }
    }

    @Test
    void skipsBrokenUserThemes(@TempDir Path dir) throws IOException {
        Files.writeString(dir.resolve("boese.json"), "{\"id\":\"x\",\"name\":\"X\",\"bg\":\"red;} .root{-fx-opacity:0\"}");
        assertEquals(10, new ThemeManager(new SettingsStore(dir.resolve("s/s.json")), dir).all().size());
    }
}
