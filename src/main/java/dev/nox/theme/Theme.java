package dev.nox.theme;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import javafx.scene.paint.Color;

import java.util.List;

/**
 * Ein Farbschema. Liegt als JSON in {@code resources/.../themes} oder in {@code ~/.nox/themes}.
 *
 * @param ansi 16 Terminalfarben in der ueblichen ANSI-Reihenfolge
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Theme(
        String id, String name, boolean dark,
        String bg, String surface, String raised, String border,
        String text, String muted,
        String accent, String accent2,
        String success, String warning, String danger, String info,
        String selection, String cursor,
        List<String> ansi) {

    /** Wirft {@link IllegalArgumentException}, wenn etwas fehlt oder keine Farbe ist. */
    public Theme validated() {
        if (id == null || id.isBlank() || name == null) throw new IllegalArgumentException("id und name sind Pflicht");
        for (String c : new String[]{bg, surface, raised, border, text, muted, accent, accent2,
                success, warning, danger, info, selection, cursor}) {
            requireHex(c);
        }
        if (ansi == null || ansi.size() != 16) throw new IllegalArgumentException("ansi braucht genau 16 Farben");
        ansi.forEach(Theme::requireHex);
        return this;
    }

    /** Nur Hex erlauben: Die Werte landen in einem Stylesheet. */
    private static void requireHex(String c) {
        if (c == null || !c.matches("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")) {
            throw new IllegalArgumentException("Keine Farbe im Format #rrggbb: " + c);
        }
    }

    /** Alle Farben als CSS-Variablen; den Rest erledigt nox.css. */
    public String toCss() {
        return ".root{"
                + "-nox-bg:" + bg + ";-nox-surface:" + surface + ";-nox-raised:" + raised + ";-nox-border:" + border
                + ";-nox-text:" + text + ";-nox-muted:" + muted
                + ";-nox-accent:" + accent + ";-nox-accent2:" + accent2 + ";-nox-on-accent:" + onColor(accent)
                + ";-nox-on-tone:" + (dark ? "#11131a" : "#ffffff")
                + ";-nox-success:" + success + ";-nox-warning:" + warning
                + ";-nox-danger:" + danger + ";-nox-info:" + info + ";-nox-selection:" + selection + ";-nox-cursor:" + cursor
                + ";-nox-syn-keyword:" + ansi.get(5) + ";-nox-syn-string:" + ansi.get(2)
                + ";-nox-syn-number:" + ansi.get(3) + ";-nox-syn-type:" + ansi.get(6)
                + ";-nox-syn-function:" + ansi.get(4) + ";-nox-syn-tag:" + ansi.get(1)
                + ";}";
    }

    /** Lesbare Schriftfarbe (hell oder dunkel) auf einer Flaeche. */
    public static String onColor(String background) {
        return luminance(Color.web(background)) > 0.3 ? "#11131a" : "#ffffff";
    }

    static double luminance(Color c) {
        return 0.2126 * linear(c.getRed()) + 0.7152 * linear(c.getGreen()) + 0.0722 * linear(c.getBlue());
    }

    private static double linear(double v) {
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }
}
