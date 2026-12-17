package dev.gimbal.theme;

import dev.gimbal.core.SettingsStore;
import dev.gimbal.core.Texts;

import java.nio.file.Path;
import java.util.Map;

/**
 * Gibt jedem Projekt seine Farbe, ueberall dieselbe und nach jedem Start wieder. Kein Rot und kein Gelb, die bedeuten
 * Fehler und Warnung.
 */
public final class ProjectColors {
    private static final String[] ON_DARK = {"#4fd1a5", "#74aef0", "#dba987", "#9fd07f", "#5cc6d6", "#a9b8d4", "#c9c08a", "#8fa8ff"};
    private static final String[] ON_LIGHT = {"#0f7a5a", "#2463ad", "#98552c", "#447322", "#126f7e", "#4c5d7c", "#6f6420", "#3d54c4"};

    private final SettingsStore settings;

    public ProjectColors(SettingsStore settings) {
        this.settings = settings;
    }

    /** Farbe als #rrggbb, passend zu hellen oder dunklen Flaechen. */
    public String of(Path project, boolean dark) {
        return (dark ? ON_DARK : ON_LIGHT)[hue(project)];
    }

    /** Die Wunschfarbe haengt am Namen; hat sie schon ein anderes Projekt, wird es die am seltensten benutzte. */
    private int hue(Path project) {
        Map<String, Integer> known = settings.get().home.projectHues;
        Integer hue = known.get(project.toString());
        if (hue != null) return Math.floorMod(hue, ON_DARK.length);
        int wish = Math.floorMod(Texts.name(project).hashCode(), ON_DARK.length);
        int best = wish;
        long fewest = Long.MAX_VALUE;
        for (int i = 0; i < ON_DARK.length; i++) {
            int candidate = (wish + i) % ON_DARK.length;
            long used = known.values().stream().filter(h -> h == candidate).count();
            if (used < fewest) {
                fewest = used;
                best = candidate;
            }
        }
        int chosen = best;
        settings.updateQuietly(s -> s.home.projectHues.put(project.toString(), chosen));
        return chosen;
    }
}
