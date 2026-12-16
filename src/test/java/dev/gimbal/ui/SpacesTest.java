package dev.gimbal.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SpacesTest {
    @Test
    void findsTheProjectBehindAFolder(@TempDir Path dir) throws Exception {
        Path repo = Files.createDirectories(dir.resolve("shop/.git")).getParent();
        Path deep = Files.createDirectories(repo.resolve("backend/src/main"));
        Files.writeString(repo.resolve("backend/pom.xml"), "<project/>");
        assertEquals(repo, Spaces.rootOf(deep), "das Repository gewinnt vor dem Maven-Modul darin");
        Path plain = Files.createDirectories(dir.resolve("web"));
        Files.writeString(plain.resolve("package.json"), "{}");
        assertEquals(plain, Spaces.rootOf(Files.createDirectories(plain.resolve("src"))));
        assertEquals(Spaces.HOME, Spaces.rootOf(Files.createDirectories(dir.resolve("lose"))));
        assertEquals(Spaces.HOME, Spaces.rootOf(null));
    }

    @Test
    void namesAndColors() {
        assertEquals("DA", Spaces.initials("demo-app"));
        assertEquals("GI", Spaces.initials("gimbal"));
        assertEquals("BT", Spaces.initials("BetterTerminal"));
        assertEquals("X", Spaces.initials("x"));
        assertEquals("Home", Spaces.name(Spaces.HOME));
        Path shop = Path.of("a", "shop");
        assertEquals(new Spaces().color(shop, true), new Spaces().color(shop, true), "bei jedem Start dieselbe Farbe");
        Spaces open = new Spaces();
        assertNotEquals(open.color(shop, true), open.color(Path.of("b", "shop"), true), "offene Spaces unterscheiden sich");
        assertNotEquals(open.color(shop, true), open.color(shop, false), "helle Themes brauchen dunklere Farben");
    }
}
