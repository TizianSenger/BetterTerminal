package dev.gimbal.companion;

import java.awt.Color;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Gehaeusefarben des Companions. */
public final class CompanionColors {
    /** Statt einer Farbe: immer die Akzentfarbe des aktiven Themes. */
    public static final String THEME = "theme";
    public static final String STANDARD = "#ff5a26";
    /** Name -> Farbe, in der Reihenfolge der Auswahl. */
    public static final Map<String, String> PRESETS;

    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("Orange", STANDARD);
        m.put("Graphite", "#4b5362");
        m.put("Mint", "#25c79b");
        m.put("Ocean", "#2f80d8");
        m.put("Sun", "#f2b01e");
        m.put("Cherry", "#d8344f");
        m.put("Violet", "#7c4dff");
        m.put("Snow", "#e9edf2");
        PRESETS = Collections.unmodifiableMap(m);
    }

    private CompanionColors() {}

    /** @param value Farbe als #rrggbb oder {@link #THEME}; Unlesbares wird Orange */
    static Color resolve(String value, String accent) {
        String hex = THEME.equals(value) ? accent : value;
        return Color.decode(hex != null && hex.matches("#[0-9a-fA-F]{6}") ? hex : STANDARD);
    }
}
