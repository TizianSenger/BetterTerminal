package dev.gimbal.media;

import dev.gimbal.media.Grade.Group;
import dev.gimbal.media.Grade.Hue;
import dev.gimbal.media.Grade.Param;
import dev.gimbal.media.Style.Look;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Licht, Farben und Looks an kleinen Bildern nachgemessen. */
class DevelopTest {
    private static int[] rgb(int p) {
        return new int[]{p >> 16 & 0xFF, p >> 8 & 0xFF, p & 0xFF};
    }

    private static BufferedImage filled(int w, int h, int argb) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out.setRGB(x, y, argb);
        return out;
    }

    private static int[] one(int color, Param p, double v) {
        return rgb(Develop.apply(filled(1, 1, 0xFF000000 | color), Grade.NONE.with(p, v)).getRGB(0, 0));
    }

    @Test
    void nothingChangesNothing() {
        BufferedImage src = filled(3, 3, 0x80123456);
        assertSame(src, Develop.apply(src, Grade.NONE));
        assertTrue(Grade.NONE.with(Param.SHADOW_HUE, 0.5).none(), "ein Farbton ohne Staerke tut nichts");
        // Auch die Tabelle selbst darf nichts verfaelschen
        int[] all = new int[256];
        for (int i = 0; i < 256; i++) all[i] = i << 24 | i << 16 | (255 - i) << 8 | i * 7 % 256;
        int[] before = all.clone();
        new Lut(Grade.NONE).apply(all, 16);
        assertArrayEquals(before, all);
    }

    @Test
    void everySliderDoesWhatItSays() {
        assertTrue(one(0x808080, Param.EXPOSURE, 0.3)[0] > 0x90);
        assertTrue(one(0xC0C0C0, Param.CONTRAST, 0.5)[0] > 0xC4 && one(0x404040, Param.CONTRAST, 0.5)[0] < 0x3C);
        assertTrue(one(0xC0C0C0, Param.CONTRAST, -0.5)[0] < 0xC0);
        assertTrue(one(0x404040, Param.SHADOWS, 1)[0] - 0x40 > 2 * (one(0xE0E0E0, Param.SHADOWS, 1)[0] - 0xE0), "Schatten wirken im Dunkeln");
        assertTrue(0xC0 - one(0xC0C0C0, Param.HIGHLIGHTS, -1)[0] > 2 * (0x20 - one(0x202020, Param.HIGHLIGHTS, -1)[0]), "Lichter im Hellen");
        assertTrue(one(0xE8E8E8, Param.WHITES, 1)[0] > 0xF8);
        assertEquals(0, one(0x101010, Param.BLACKS, -1)[0]);
        int[] warm = one(0x808080, Param.TEMPERATURE, 0.5);
        assertTrue(warm[0] > warm[2] + 20);
        int[] magenta = one(0x808080, Param.TINT, 1);
        assertTrue(magenta[0] > magenta[1] && magenta[2] > magenta[1]);
        int[] grey = one(0x3070C0, Param.SATURATION, -1);
        assertEquals(grey[0], grey[2], 1);
        int[] dull = one(0x708090, Param.VIBRANCE, 1);
        assertTrue(dull[2] - dull[0] > 0x20 + 10);
        assertTrue(one(0, Param.FADE, 1)[0] > 20, "Schwarz wird grau");
        assertArrayEquals(new int[]{0, 0, 0}, one(0, Param.SHADOW_TONE, 1), "reines Schwarz bekommt keinen Schleier");
    }

    @Test
    void toningColorsLightAndDarkApart() {
        Grade blueAndOrange = Grade.NONE.with(Param.SHADOW_HUE, 0.6).with(Param.SHADOW_TONE, 1).with(Param.HIGHLIGHT_HUE, 0.1).with(Param.HIGHLIGHT_TONE, 1);
        int[] dark = rgb(Develop.apply(filled(1, 1, 0xFF404040), blueAndOrange).getRGB(0, 0));
        int[] bright = rgb(Develop.apply(filled(1, 1, 0xFFC0C0C0), blueAndOrange).getRGB(0, 0));
        assertTrue(dark[2] > dark[0] + 20);
        assertTrue(bright[0] > bright[2] + 20);
    }

    @Test
    void mixerChangesOneColorOnly() {
        for (Hue h : Hue.values()) {
            double[] c = Grade.fromHsl(h.degrees, 1, 0.5);
            int color = (int) Math.round(c[0] * 255) << 16 | (int) Math.round(c[1] * 255) << 8 | (int) Math.round(c[2] * 255);
            int[] grey = one(color, h.saturation(), -1);
            assertEquals(grey[0], grey[1], 3, h + " wird grau");
            assertEquals(grey[1], grey[2], 3, h + " wird grau");
            int other = 0xFFFFFF - color;
            int[] kept = one(other, h.saturation(), -1);
            assertArrayEquals(rgb(other), kept, "die Gegenfarbe von " + h + " bleibt");
            assertFalse(h.toString().isBlank());
        }
        assertTrue(one(0xFF0000, Param.RED_HUE, 1)[1] > 0x60, "Rot wandert zu Orange");
        assertTrue(one(0x0040FF, Param.BLUE_LIGHTNESS, 1)[0] > 0x40);
        assertArrayEquals(new int[]{0x80, 0x80, 0x80}, one(0x808080, Param.RED_LIGHTNESS, 1), "Grau hat keinen Farbton");
    }

    @Test
    void effectsDependOnThePlace() {
        BufferedImage grey = filled(100, 60, 0xFF808080);
        BufferedImage dark = Develop.apply(grey, Grade.NONE.with(Param.VIGNETTE, 1));
        assertEquals(0x80, rgb(dark.getRGB(50, 30))[0], 1, "die Mitte bleibt");
        assertTrue(rgb(dark.getRGB(0, 0))[0] < 0x40);
        assertTrue(rgb(Develop.apply(grey, Grade.NONE.with(Param.VIGNETTE, -1)).getRGB(0, 0))[0] > 0xC0);
        BufferedImage grain = Develop.apply(grey, Grade.NONE.with(Param.GRAIN, 1));
        assertNotEquals(grain.getRGB(1, 1), grain.getRGB(2, 1));
        assertEquals(grain.getRGB(1, 1), Develop.apply(grey, Grade.NONE.with(Param.GRAIN, 1)).getRGB(1, 1), "immer dasselbe Korn");
        BufferedImage edge = filled(100, 60, 0xFF606060);
        for (int y = 0; y < 60; y++) for (int x = 50; x < 100; x++) edge.setRGB(x, y, 0xFFA0A0A0);
        for (Param p : new Param[]{Param.SHARPNESS, Param.CLARITY}) {
            BufferedImage sharp = Develop.apply(edge, Grade.NONE.with(p, 1));
            assertTrue(rgb(sharp.getRGB(50, 30))[0] > 0xA0 && rgb(sharp.getRGB(49, 30))[0] < 0x60, p + " betont die Kante");
        }
        BufferedImage quiet = Develop.apply(grain, Grade.NONE.with(Param.DENOISE, 1));
        assertTrue(spread(quiet) < spread(grain) / 2, "weniger Rauschen");
        assertTrue(rgb(Develop.apply(edge, Grade.NONE.with(Param.DENOISE, 0.3)).getRGB(50, 30))[0] > 0x98, "die Kante bleibt");
    }

    private static double spread(BufferedImage image) {
        double sum = 0;
        for (int x = 20; x < 80; x++) sum += Math.pow(rgb(image.getRGB(x, 30))[0] - 0x80, 2);
        return Math.sqrt(sum / 60);
    }

    @Test
    void autoImprovesDarkAndPaleImages() {
        BufferedImage dark = new BufferedImage(200, 50, BufferedImage.TYPE_INT_ARGB);
        BufferedImage pale = new BufferedImage(200, 50, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 200; x++) {
            for (int y = 0; y < 50; y++) {
                int d = 10 + x / 3;
                dark.setRGB(x, y, 0xFF000000 | d << 16 | d << 8 | d);
                int p = 90 + x / 3;
                pale.setRGB(x, y, 0xFF000000 | p << 16 | p << 8 | p + 30);
            }
        }
        assertTrue(Develop.auto(dark).get(Param.EXPOSURE) > 0.2);
        Grade better = Develop.auto(pale);
        assertTrue(better.get(Param.BLACKS) < -0.2 && better.get(Param.WHITES) > 0.2, "volle Spanne: " + better.values());
        assertTrue(better.get(Param.TEMPERATURE) > 0, "gegen den Blaustich");
        assertTrue(Develop.auto(filled(20, 20, 0xFF336699)).none(), "eine Flaeche hat nichts zu verbessern");
        assertEquals(0, Develop.histogram(filled(5, 5, 0))[3][0], "Durchsichtiges zaehlt nicht");
    }

    @Test
    void looksCombineWithOwnSliders() {
        Look look = Looks.BUILT_IN.stream().filter(l -> "Cinematic".equals(l.name())).findFirst().orElseThrow();
        Style s = Style.NONE.with(look).strong(0.5).with(Param.CONTRAST, 0.1);
        assertEquals(look.grade().get(Param.CONTRAST) / 2 + 0.1, s.grade().get(Param.CONTRAST), 1e-9);
        assertEquals(look.grade().get(Param.SHADOW_HUE), s.grade().get(Param.SHADOW_HUE), "Farbtoene werden nicht schwaecher");
        Style own = s.with(Param.SHADOW_TONE, 0.2).with(Param.SHADOW_HUE, 0.1).with(Param.HIGHLIGHT_TONE, 0.2).with(Param.HIGHLIGHT_HUE, 0.7);
        assertEquals(0.1, own.grade().get(Param.SHADOW_HUE), "der eigene Farbton gilt");
        assertEquals(0.7, own.grade().get(Param.HIGHLIGHT_HUE));
        assertEquals(1, Grade.NONE.with(Param.CONTRAST, 5).get(Param.CONTRAST), "nie ueber den Rand");
        assertEquals(0, Grade.NONE.with(Param.GRAIN, -1).get(Param.GRAIN));
        for (Look l : Looks.BUILT_IN) assertEquals(l == Look.ORIGINAL, l.grade().none(), l.name());
        assertEquals(24, java.util.Arrays.stream(Param.values()).filter(p -> p.group == Group.MIXER).count());
    }

    @Test
    void curvesBendWithoutWaves() {
        Curve straight = new Curve(0, 0, 0, 0, 0);
        assertEquals(0.37, straight.at(0.37));
        Curve s = new Curve(0, -0.3, 0, 0.3, 0);
        assertEquals(0.25 - 0.15, s.at(0.25), 1e-9);
        assertTrue(s.at(0.8) > 0.8 && s.at(0.1) < 0.1);
        Curve flat = new Curve(1, 0.5, 0, -0.5, -1); // alles auf eine Hoehe gezogen
        for (double x = 0; x <= 1; x += 0.05) assertEquals(0.5, flat.at(x), 1e-9);
        double before = -1;
        for (double x = 0; x <= 1; x += 0.01) {
            double y = new Curve(0, 0.9, 0.4, 0, 0).at(x);
            assertTrue(y >= before - 1e-9, "nie wieder abwaerts");
            before = y;
        }
        int[] red = rgb(Develop.apply(filled(1, 1, 0xFF808080), Grade.NONE.with(Grade.Channel.RED.point(2), 0.4)).getRGB(0, 0));
        assertTrue(red[0] > 0xA0 && red[1] == 0x80 && red[2] == 0x80, "nur Rot");
        assertTrue(one(0x808080, Param.CURVE_ALL_2, -0.4)[1] < 0x60);
    }

    @Test
    void wheelsReachTheirPartOfTheLight() {
        Grade middle = Grade.NONE.with(Param.MIDTONE_HUE, 0).with(Param.MIDTONE_TONE, 1);
        int grey = rgb(Develop.apply(filled(1, 1, 0xFF808080), middle).getRGB(0, 0))[0];
        int bright = rgb(Develop.apply(filled(1, 1, 0xFFF8F8F8), middle).getRGB(0, 0))[0];
        assertTrue(grey > 0xA0 && bright < 0xFF, "Mitten ja, Lichter kaum");
    }

    @Test
    void glowSpreadsLight() {
        BufferedImage lamp = filled(200, 100, 0xFF101010);
        for (int x = 90; x < 110; x++) for (int y = 40; y < 60; y++) lamp.setRGB(x, y, 0xFFFFFFFF);
        BufferedImage out = Develop.apply(lamp, Grade.NONE.with(Param.GLOW, 1));
        assertTrue(rgb(out.getRGB(88, 50))[0] > 0x20, "neben der Lampe heller");
        assertEquals(0x10, rgb(out.getRGB(5, 5))[0], 1, "weit weg nicht");
    }

    @Test
    void areasChangeOnlyTheirPart() {
        BufferedImage grey = filled(100, 60, 0xFF808080);
        Grade dark = Grade.NONE.with(Param.EXPOSURE, -0.5);
        Area sky = new Area(Area.Kind.LINEAR, 0.5, 0.2, 0.5, 0.6, false, dark);
        BufferedImage out = Develop.apply(grey, Style.NONE.with(java.util.List.of(sky)));
        assertTrue(rgb(out.getRGB(50, 2))[0] < 0x68);
        assertEquals(0x80, rgb(out.getRGB(50, 50))[0], 1);
        Area spot = new Area(Area.Kind.RADIAL, 0.5, 0.5, 0.7, 0.8, false, dark);
        assertEquals(1, spot.at(50, 30, 100, 60), 1e-9);
        assertEquals(0, spot.at(1, 1, 100, 60), 1e-9);
        assertEquals(1, spot.invert().at(1, 1, 100, 60), 1e-9);
        assertEquals(0xFF000000, spot.mask(100, 60).getRGB(0, 0));
        assertEquals(0xFFFFFFFF, spot.mask(100, 60).getRGB(50, 30));
        // Unschaerfe nur aussen: Die Kante in der Mitte bleibt
        BufferedImage edge = filled(300, 200, 0xFF000000);
        for (int y = 0; y < 200; y++) for (int x = 0; x < 300; x += 2) edge.setRGB(x, y, 0xFFFFFFFF);
        Area around = new Area(Area.Kind.RADIAL, 0.5, 0.5, 0.8, 0.8, true, Grade.NONE.with(Param.BLUR, 1).with(Param.CLARITY, 0.2));
        BufferedImage soft = Develop.apply(edge, Style.NONE.with(java.util.List.of(around)));
        assertEquals(255, rgb(soft.getRGB(150, 100))[0] - rgb(soft.getRGB(151, 100))[0]);
        assertTrue(Math.abs(rgb(soft.getRGB(4, 4))[0] - rgb(soft.getRGB(5, 4))[0]) < 40);
        Area moved = spot.moved(0.1, 0).stretched(0.9, 0.5);
        assertEquals(0.6, moved.x(), 1e-9);
        assertEquals(0.02, moved.y2() - moved.y(), 1e-9, "nie ganz flach");
        assertEquals(0.3, sky.stretched(0.3, 0.9).x2(), 1e-9);
        assertTrue(Style.NONE.with(java.util.List.of(spot.with(Grade.NONE))).none());
        for (Area.Idea idea : Area.IDEAS) assertFalse(idea.area().grade().none(), idea.name());
    }

    @Test
    void savesOwnLooks(@TempDir Path dir) throws Exception {
        Looks looks = new Looks(dir.resolve("looks.json"));
        assertEquals(Looks.BUILT_IN, looks.all());
        Grade mine = new Grade(Map.of(Param.CONTRAST, 0.3, Param.GREEN_HUE, -0.2));
        looks.save("Meiner", mine);
        looks.save("Zweiter", Grade.NONE.with(Param.FADE, 1));
        looks.delete("Zweiter");
        looks.delete("gibt es nicht");
        Look back = new Looks(dir.resolve("looks.json")).all().get(Looks.BUILT_IN.size());
        assertEquals(new Look("Meiner", Looks.MINE, mine, true), back);
        assertTrue(Looks.taken("noir") && !Looks.taken("Meiner"));
        Files.writeString(dir.resolve("looks.json"), "{\"Neu\": {\"CONTRAST\": 0.5, \"GIBT_ES_NICHT\": 1}}");
        assertEquals(Map.of(Param.CONTRAST, 0.5), looks.all().get(Looks.BUILT_IN.size()).grade().values());
    }
}
