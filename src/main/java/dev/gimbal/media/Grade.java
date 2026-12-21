package dev.gimbal.media;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Farben und Licht als reine Zahlen, unveraenderlich. Dieselben Werte gelten fuer Bilder und Videos: {@link Lut} macht
 * daraus eine Farbtabelle, {@link Develop} rechnet sie in Bilder ein, {@link VideoEdit} gibt sie an FFmpeg weiter.
 *
 * @param values nur was nicht 0 ist
 */
record Grade(Map<Param, Double> values) {
    static final Grade NONE = new Grade(Map.of());
    private static final double GAMMA = 2.2;

    enum Group { LIGHT, CURVE, COLOR, MIXER, TONING, EFFECTS, DETAIL, AREA }

    /** Wofuer eine Gradationskurve gilt. */
    enum Channel {
        ALL, RED, GREEN, BLUE;

        /** @param i Punkt der Kurve, 0 = ganz dunkel */
        Param point(int i) {
            return Param.valueOf("CURVE_" + name() + "_" + i);
        }
    }

    /** Ein Farbrad: Farbton und Staerke fuer einen Teil der Helligkeit. */
    enum Wheel {
        SHADOWS("Shadows", "SHADOW"), MIDTONES("Midtones", "MIDTONE"), HIGHLIGHTS("Highlights", "HIGHLIGHT");

        final String title;
        private final String prefix;

        Wheel(String title, String prefix) {
            this.title = title;
            this.prefix = prefix;
        }

        Param hue() {
            return Param.valueOf(prefix + "_HUE");
        }

        Param tone() {
            return Param.valueOf(prefix + "_TONE");
        }

        private double weight(double y) {
            return switch (this) {
                // Reines Schwarz bleibt schwarz, sonst laege ein Schleier ueber dunklen Bildern
                case SHADOWS -> (1 - y) * (1 - y) * Math.min(1, y * 6);
                case MIDTONES -> 3 * y * (1 - y);
                case HIGHLIGHTS -> y * y;
            };
        }
    }

    /** Die Farben des Mischers. */
    enum Hue {
        RED("Reds", 0), ORANGE("Oranges", 30), YELLOW("Yellows", 60), GREEN("Greens", 120), AQUA("Aquas", 180), BLUE("Blues", 225),
        PURPLE("Purples", 270), MAGENTA("Magentas", 315);

        final String title;
        final double degrees;

        Hue(String title, double degrees) {
            this.title = title;
            this.degrees = degrees;
        }

        Param shift() {
            return Param.valueOf(name() + "_HUE");
        }

        Param saturation() {
            return Param.valueOf(name() + "_SATURATION");
        }

        Param lightness() {
            return Param.valueOf(name() + "_LIGHTNESS");
        }

        @Override
        public String toString() {
            return title;
        }
    }

    /** Alle Werte gehen von -1 oder 0 bis 1; 0 heisst unveraendert. */
    enum Param {
        EXPOSURE("Exposure", Group.LIGHT, -1), CONTRAST("Contrast", Group.LIGHT, -1), HIGHLIGHTS("Highlights", Group.LIGHT, -1),
        SHADOWS("Shadows", Group.LIGHT, -1), WHITES("Whites", Group.LIGHT, -1), BLACKS("Blacks", Group.LIGHT, -1),
        TEMPERATURE("Temperature", Group.COLOR, -1), TINT("Tint", Group.COLOR, -1), VIBRANCE("Vibrance", Group.COLOR, -1),
        SATURATION("Saturation", Group.COLOR, -1),
        RED_HUE, RED_SATURATION, RED_LIGHTNESS, ORANGE_HUE, ORANGE_SATURATION, ORANGE_LIGHTNESS,
        YELLOW_HUE, YELLOW_SATURATION, YELLOW_LIGHTNESS, GREEN_HUE, GREEN_SATURATION, GREEN_LIGHTNESS,
        AQUA_HUE, AQUA_SATURATION, AQUA_LIGHTNESS, BLUE_HUE, BLUE_SATURATION, BLUE_LIGHTNESS,
        PURPLE_HUE, PURPLE_SATURATION, PURPLE_LIGHTNESS, MAGENTA_HUE, MAGENTA_SATURATION, MAGENTA_LIGHTNESS,
        SHADOW_HUE("Shadow color", Group.TONING, 0), SHADOW_TONE("Shadow strength", Group.TONING, 0),
        MIDTONE_HUE("Midtone color", Group.TONING, 0), MIDTONE_TONE("Midtone strength", Group.TONING, 0),
        HIGHLIGHT_HUE("Highlight color", Group.TONING, 0), HIGHLIGHT_TONE("Highlight strength", Group.TONING, 0),
        CLARITY("Clarity", Group.EFFECTS, -1), GLOW("Glow", Group.EFFECTS, 0), FADE("Fade", Group.EFFECTS, 0), VIGNETTE("Vignette", Group.EFFECTS, -1),
        GRAIN("Grain", Group.EFFECTS, 0),
        SHARPNESS("Sharpness", Group.DETAIL, 0), DENOISE("Noise reduction", Group.DETAIL, 0),
        /** Nur in einem {@link Area Bereich}. */
        BLUR("Blur", Group.AREA, 0),
        CURVE_ALL_0(Group.CURVE), CURVE_ALL_1(Group.CURVE), CURVE_ALL_2(Group.CURVE), CURVE_ALL_3(Group.CURVE), CURVE_ALL_4(Group.CURVE),
        CURVE_RED_0(Group.CURVE), CURVE_RED_1(Group.CURVE), CURVE_RED_2(Group.CURVE), CURVE_RED_3(Group.CURVE), CURVE_RED_4(Group.CURVE),
        CURVE_GREEN_0(Group.CURVE), CURVE_GREEN_1(Group.CURVE), CURVE_GREEN_2(Group.CURVE), CURVE_GREEN_3(Group.CURVE), CURVE_GREEN_4(Group.CURVE),
        CURVE_BLUE_0(Group.CURVE), CURVE_BLUE_1(Group.CURVE), CURVE_BLUE_2(Group.CURVE), CURVE_BLUE_3(Group.CURVE), CURVE_BLUE_4(Group.CURVE);

        final String title;
        final Group group;
        final double min;

        Param(String title, Group group, double min) {
            this.title = title;
            this.group = group;
            this.min = min;
        }

        /** Ein Wert des Mischers; wie er heisst, steht an dessen Reglern. */
        Param() {
            this("", Group.MIXER, -1);
        }

        /** Ein Punkt einer Kurve. */
        Param(Group group) {
            this("", group, -1);
        }

        /** Ein Farbton statt einer Staerke: 0 bis 1 ist einmal um den Farbkreis. */
        boolean isHue() {
            return this == SHADOW_HUE || this == MIDTONE_HUE || this == HIGHLIGHT_HUE;
        }

        /** Aendert Farben unabhaengig davon, wo sie im Bild stehen; das passt in eine Tabelle. */
        boolean inTable() {
            return group != Group.DETAIL && group != Group.AREA && (group != Group.EFFECTS || this == FADE);
        }

        double inside(double v) {
            return Math.max(min, Math.min(1, v));
        }
    }

    Grade {
        Map<Param, Double> clean = new EnumMap<>(Param.class);
        values.forEach((p, v) -> {
            double inside = p.inside(v);
            if (Math.abs(inside) > 1e-6) clean.put(p, inside);
        });
        values = Collections.unmodifiableMap(clean);
    }

    double get(Param p) {
        return values.getOrDefault(p, 0.0);
    }

    Grade with(Param p, double v) {
        Map<Param, Double> next = new EnumMap<>(Param.class);
        next.putAll(values);
        next.put(p, v);
        return new Grade(next);
    }

    boolean none() {
        return values.keySet().stream().allMatch(Param::isHue);
    }

    boolean changesColors() {
        return values.keySet().stream().anyMatch(p -> p.inTable() && !p.isHue());
    }

    /** Schwaecher oder staerker; Farbtoene bleiben, wie sie sind. */
    Grade scaled(double factor) {
        Map<Param, Double> next = new EnumMap<>(Param.class);
        values.forEach((p, v) -> next.put(p, p.isHue() ? v : v * factor));
        return new Grade(next);
    }

    /** Beides zusammen. Farbtoene lassen sich nicht addieren; der eigene gilt, sobald er eine Staerke hat. */
    Grade plus(Grade own) {
        Map<Param, Double> next = new EnumMap<>(Param.class);
        next.putAll(values);
        own.values.forEach((p, v) -> {
            if (!p.isHue()) next.merge(p, v, Double::sum);
        });
        for (Wheel w : Wheel.values()) if (own.get(w.tone()) > 0) next.put(w.hue(), own.get(w.hue()));
        return new Grade(next);
    }

    Curve curve(Channel c) {
        double[] offsets = new double[Curve.POINTS];
        for (int i = 0; i < offsets.length; i++) offsets[i] = get(c.point(i));
        return new Curve(offsets);
    }

    // ---------------------------------------------------------------- Eine Farbe

    /** Die Rechnung fuer eine Farbe, vorbereitet fuer viele Aufrufe. */
    final class Mapper {
        private final double[] gain = gains();
        private final double contrast = get(Param.CONTRAST);
        private final double highlights = get(Param.HIGHLIGHTS);
        private final double shadows = get(Param.SHADOWS);
        private final double whites = get(Param.WHITES);
        private final double blacks = get(Param.BLACKS);
        private final double vibrance = get(Param.VIBRANCE);
        private final double saturation = get(Param.SATURATION);
        private final double fade = get(Param.FADE);
        private final double[][] tints = Arrays.stream(Wheel.values()).map(w -> tint(w.hue(), w.tone())).toArray(double[][]::new);
        private final Curve all = Grade.this.curve(Channel.ALL);
        private final Curve[] curves = {Grade.this.curve(Channel.RED), Grade.this.curve(Channel.GREEN), Grade.this.curve(Channel.BLUE)};
        /** Farbton in Grad, dahinter Verschiebung, Saettigung und Helligkeit; leer = der Mischer ist aus. */
        private final List<double[]> mixer = mixer();

        private double[] gains() {
            double r = 1 + 0.5 * get(Param.TEMPERATURE);
            double g = 1 - 0.2 * get(Param.TINT);
            double b = 1 - 0.5 * get(Param.TEMPERATURE);
            // Waermer soll nicht zugleich heller heissen
            double light = Math.pow(2, 2 * get(Param.EXPOSURE)) / luma(r, g, b);
            return new double[]{Math.pow(r * light, 1 / GAMMA), Math.pow(g * light, 1 / GAMMA), Math.pow(b * light, 1 / GAMMA)};
        }

        private List<double[]> mixer() {
            List<double[]> out = new ArrayList<>();
            boolean any = false;
            for (Hue h : Hue.values()) {
                double[] m = {h.degrees, get(h.shift()), get(h.saturation()), get(h.lightness())};
                any |= m[1] != 0 || m[2] != 0 || m[3] != 0;
                out.add(m);
            }
            return any ? out : List.of();
        }

        /** Was die Toenung auf jeden Kanal legt; sie aendert die Helligkeit nicht. */
        private double[] tint(Param hue, Param strength) {
            double[] c = fromHsl(get(hue) * 360, 1, 0.5);
            double grey = luma(c[0], c[1], c[2]);
            for (int i = 0; i < 3; i++) c[i] = (c[i] - grey) * get(strength) * 0.3;
            return c;
        }

        /** Rechnet Rot, Gruen und Blau (0 bis 1) an Ort und Stelle um. */
        void map(double[] c) {
            for (int i = 0; i < 3; i++) c[i] = clamp(c[i] * gain[i]);
            tones(c);
            for (int i = 0; i < 3; i++) c[i] = curves[i].at(all.at(contrasted(c[i])));
            if (!mixer.isEmpty()) mix(c);
            double y = luma(c[0], c[1], c[2]);
            double spread = Math.max(c[0], Math.max(c[1], c[2])) - Math.min(c[0], Math.min(c[1], c[2]));
            // Vibrance laesst schon kraeftige Farben in Ruhe
            double factor = (1 + saturation) * (1 + vibrance * (vibrance > 0 ? 1 - spread : 1 - spread / 2));
            for (int i = 0; i < 3; i++) {
                double v = y + (c[i] - y) * factor;
                for (Wheel w : Wheel.values()) v += tints[w.ordinal()][i] * w.weight(y);
                c[i] = clamp(fade * 0.14 + v * (1 - fade * 0.2));
            }
        }

        /** Lichter, Schatten, Weiss und Schwarz: jeder Regler hat seinen Bereich der Helligkeit. */
        private void tones(double[] c) {
            if (highlights == 0 && shadows == 0 && whites == 0 && blacks == 0) return;
            double y = luma(c[0], c[1], c[2]);
            double dark = 1 - y;
            double lift = shadows * (shadows > 0 ? 0.2 : 0.13) * 6.75 * y * dark * dark
                    + highlights * (highlights > 0 ? 0.13 : 0.2) * 6.75 * y * y * dark
                    + whites * 0.25 * y * y * y * y
                    + blacks * 0.15 * dark * dark * dark * dark;
            double wanted = Math.max(0, y + lift);
            // Malnehmen haelt den Farbton; fast Schwarzes bekaeme davon aber Farbrauschen
            double factor = y > 0.02 ? Math.min(4, wanted / y) : 1;
            double rest = wanted - y * factor;
            for (int i = 0; i < 3; i++) c[i] = clamp(c[i] * factor + rest);
        }

        private double contrasted(double v) {
            return contrast < 0 ? 0.5 + (v - 0.5) * (1 + 0.6 * contrast) : v + (smooth(smooth(v)) - v) * contrast;
        }

        private void mix(double[] c) {
            double[] hsl = toHsl(c);
            double[] sum = new double[4];
            int n = mixer.size();
            for (int i = 0; i < n; i++) {
                double[] m = mixer.get(i);
                double w = weight(hsl[0], mixer.get((i + n - 1) % n)[0], m[0], mixer.get((i + 1) % n)[0]);
                for (int k = 1; k < 4; k++) sum[k] += w * m[k];
            }
            double strength = Math.min(1, hsl[1] * 2); // Grau hat keinen Farbton
            double[] out = fromHsl(hsl[0] + 30 * sum[1], clamp(hsl[1] * (1 + sum[2])), clamp(hsl[2] + sum[3] * strength * 0.25));
            System.arraycopy(out, 0, c, 0, 3);
        }
    }

    /** 1 beim Farbton selbst, 0 beim Nachbarn, dazwischen gerade. */
    private static double weight(double hue, double before, double at, double after) {
        double d = angle(hue - at);
        double room = d < 0 ? angle(at - before) : angle(after - at);
        return Math.max(0, 1 - Math.abs(d) / room);
    }

    /** Derselbe Winkel zwischen -180 und 180 Grad. */
    private static double angle(double degrees) {
        return ((degrees + 180) % 360 + 360) % 360 - 180;
    }

    static double luma(double r, double g, double b) {
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    /** Weicher Uebergang von 0 nach 1. */
    static double smooth(double v) {
        double x = clamp(v);
        return x * x * (3 - 2 * x);
    }

    static double clamp(double v) {
        return v < 0 ? 0 : Math.min(1, v);
    }

    static double[] toHsl(double[] c) {
        double max = Math.max(c[0], Math.max(c[1], c[2]));
        double min = Math.min(c[0], Math.min(c[1], c[2]));
        double d = max - min;
        double l = (max + min) / 2;
        if (d < 1e-9) return new double[]{0, 0, l};
        double h = max == c[0] ? (c[1] - c[2]) / d : max == c[1] ? 2 + (c[2] - c[0]) / d : 4 + (c[0] - c[1]) / d;
        return new double[]{(h * 60 + 360) % 360, d / (1 - Math.abs(2 * l - 1)), l};
    }

    static double[] fromHsl(double hue, double s, double l) {
        double a = s * Math.min(l, 1 - l);
        return new double[]{channel(hue, 0, a, l), channel(hue, 8, a, l), channel(hue, 4, a, l)};
    }

    private static double channel(double hue, int offset, double a, double l) {
        double k = ((offset + hue / 30) % 12 + 12) % 12;
        return l - a * Math.max(-1, Math.min(Math.min(k - 3, 9 - k), 1));
    }
}
