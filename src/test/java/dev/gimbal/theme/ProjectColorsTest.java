package dev.gimbal.theme;

import dev.gimbal.core.SettingsStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ProjectColorsTest {
    @Test
    void everyProjectKeepsItsOwnColor(@TempDir Path dir) {
        SettingsStore store = new SettingsStore(dir.resolve("s.json"));
        ProjectColors colors = new ProjectColors(store);
        Path shop = Path.of("a", "shop");
        Path other = Path.of("b", "shop");
        String first = colors.of(shop, true);
        assertNotEquals(first, colors.of(other, true), "gleicher Name, trotzdem unterscheidbar");
        assertNotEquals(first, colors.of(shop, false), "helle Themes brauchen dunklere Farben");
        assertEquals(first, new ProjectColors(store).of(shop, true), "nach dem Neustart dieselbe");
        for (int i = 0; i < 30; i++) assertTrue(colors.of(Path.of("p" + i), true).startsWith("#"), "auch mit mehr Projekten als Farben");
    }
}
