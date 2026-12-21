package dev.gimbal.media;

import com.fasterxml.jackson.core.type.TypeReference;
import dev.gimbal.core.Json;
import dev.gimbal.media.Grade.Param;
import dev.gimbal.media.Style.Look;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static dev.gimbal.media.Grade.Param.*;

/** Die fertigen Looks und die eigenen des Nutzers; die stehen in looks.json im Profil. Lesen und Schreiben blockiert. */
final class Looks {
    static final List<Look> BUILT_IN = List.of(
            Look.ORIGINAL,
            look("Vivid", "Everyday", CONTRAST, 0.25, VIBRANCE, 0.5, SATURATION, 0.1, CLARITY, 0.2),
            look("Clear screen", "Everyday", CONTRAST, 0.2, WHITES, 0.3, SHARPNESS, 0.35, CLARITY, 0.15),
            look("Soft skin", "Everyday", CLARITY, -0.25, SHADOWS, 0.2, ORANGE_LIGHTNESS, 0.2, ORANGE_SATURATION, -0.1, TEMPERATURE, 0.08, GLOW, 0.15),
            look("Food", "Everyday", TEMPERATURE, 0.15, VIBRANCE, 0.4, SHADOWS, 0.2, RED_SATURATION, 0.15, YELLOW_LIGHTNESS, 0.15, CONTRAST, 0.1),
            look("Pastel", "Everyday", CONTRAST, -0.3, EXPOSURE, 0.12, SHADOWS, 0.35, FADE, 0.35, VIBRANCE, 0.15),
            look("Cinematic", "Cinema", CONTRAST, 0.25, HIGHLIGHTS, -0.3, SHADOW_HUE, 0.52, SHADOW_TONE, 0.55, HIGHLIGHT_HUE, 0.09, HIGHLIGHT_TONE, 0.4,
                    SATURATION, -0.1, VIGNETTE, 0.25),
            look("Blockbuster", "Cinema", CONTRAST, 0.4, SHADOW_HUE, 0.54, SHADOW_TONE, 0.8, MIDTONE_HUE, 0.07, MIDTONE_TONE, 0.35, HIGHLIGHT_HUE, 0.1,
                    HIGHLIGHT_TONE, 0.5, CLARITY, 0.25, VIGNETTE, 0.3),
            look("Thriller", "Cinema", SATURATION, -0.45, CONTRAST, 0.3, TEMPERATURE, -0.2, SHADOW_HUE, 0.45, SHADOW_TONE, 0.4, EXPOSURE, -0.08,
                    VIGNETTE, 0.4),
            look("Western", "Cinema", TEMPERATURE, 0.35, SATURATION, -0.2, CONTRAST, 0.25, MIDTONE_HUE, 0.1, MIDTONE_TONE, 0.4, BLUE_SATURATION, -0.4,
                    GRAIN, 0.2),
            look("Dream", "Cinema", GLOW, 0.7, CLARITY, -0.3, EXPOSURE, 0.05, HIGHLIGHT_HUE, 0.92, HIGHLIGHT_TONE, 0.3, SHADOWS, 0.2),
            look("Neon night", "Cinema", TEMPERATURE, -0.2, TINT, 0.25, CONTRAST, 0.3, SHADOW_HUE, 0.68, SHADOW_TONE, 0.5, HIGHLIGHT_HUE, 0.9,
                    HIGHLIGHT_TONE, 0.4, VIBRANCE, 0.35, GLOW, 0.35),
            look("Vintage", "Film", FADE, 0.6, TEMPERATURE, 0.2, SATURATION, -0.25, SHADOW_HUE, 0.45, SHADOW_TONE, 0.25, HIGHLIGHT_HUE, 0.12,
                    HIGHLIGHT_TONE, 0.4, GRAIN, 0.3, VIGNETTE, 0.3),
            look("Faded film", "Film", FADE, 0.9, CONTRAST, -0.1, SATURATION, -0.2, HIGHLIGHTS, -0.2, GRAIN, 0.2),
            look("Slide film", "Film", CONTRAST, 0.35, SATURATION, 0.2, BLUE_SATURATION, 0.2, GREEN_HUE, 0.1, HIGHLIGHTS, -0.15, GRAIN, 0.1),
            look("Instant", "Film", FADE, 0.45, HIGHLIGHT_HUE, 0.15, HIGHLIGHT_TONE, 0.5, SHADOW_HUE, 0.6, SHADOW_TONE, 0.4, CONTRAST, -0.1,
                    EXPOSURE, 0.08, VIGNETTE, 0.2),
            look("Cross process", "Film", CURVE_RED_1, -0.2, CURVE_RED_3, 0.2, CURVE_GREEN_1, -0.05, CURVE_GREEN_3, 0.15, CURVE_BLUE_0, 0.25, CURVE_BLUE_4, -0.25,
                    SATURATION, 0.1),
            look("Seventies", "Film", CURVE_BLUE_0, 0.2, CURVE_BLUE_4, -0.35, CURVE_RED_2, 0.1, FADE, 0.3, SATURATION, -0.1, GRAIN, 0.25),
            look("Golden hour", "Nature", TEMPERATURE, 0.3, EXPOSURE, 0.05, SHADOWS, 0.2, HIGHLIGHT_HUE, 0.11, HIGHLIGHT_TONE, 0.45, VIBRANCE, 0.25,
                    GLOW, 0.2),
            look("Cold", "Nature", TEMPERATURE, -0.3, CONTRAST, 0.15, SHADOW_HUE, 0.6, SHADOW_TONE, 0.35, SATURATION, -0.15),
            look("Forest", "Nature", GREEN_HUE, 0.25, GREEN_SATURATION, -0.25, GREEN_LIGHTNESS, -0.25, YELLOW_HUE, 0.3, YELLOW_SATURATION, -0.3,
                    SHADOW_HUE, 0.4, SHADOW_TONE, 0.3, CONTRAST, 0.15),
            look("Autumn", "Nature", GREEN_HUE, -0.9, GREEN_SATURATION, -0.1, YELLOW_HUE, -0.6, ORANGE_SATURATION, 0.25, TEMPERATURE, 0.15,
                    CONTRAST, 0.1),
            look("Ocean", "Nature", BLUE_SATURATION, 0.35, AQUA_SATURATION, 0.35, AQUA_HUE, 0.2, ORANGE_LIGHTNESS, 0.1, TEMPERATURE, -0.12,
                    VIBRANCE, 0.2),
            look("Storm", "Nature", SATURATION, -0.4, CLARITY, 0.6, HIGHLIGHTS, -0.4, SHADOWS, 0.2, TEMPERATURE, -0.12, VIGNETTE, 0.35),
            look("Black & white", "Black & white", SATURATION, -1, CONTRAST, 0.15),
            look("Noir", "Black & white", SATURATION, -1, CONTRAST, 0.7, BLACKS, -0.4, CLARITY, 0.3, VIGNETTE, 0.55, GRAIN, 0.35),
            look("Silver", "Black & white", SATURATION, -1, CURVE_ALL_0, 0.12, CURVE_ALL_3, 0.12, CLARITY, 0.35, GRAIN, 0.15),
            look("Sepia", "Black & white", SATURATION, -1, SHADOW_HUE, 0.08, SHADOW_TONE, 0.5, HIGHLIGHT_HUE, 0.11, HIGHLIGHT_TONE, 0.65, FADE, 0.2),
            look("Infrared", "Black & white", GREEN_LIGHTNESS, 0.8, YELLOW_LIGHTNESS, 0.5, BLUE_LIGHTNESS, -0.7, SATURATION, -1, GLOW, 0.5, CONTRAST, 0.2));

    static final String MINE = "Mine";
    private static final TypeReference<LinkedHashMap<String, Map<String, Double>>> SAVED = new TypeReference<>() { };

    private final Path file;

    Looks(Path file) {
        this.file = file;
    }

    /** @param values abwechselnd Regler und Wert */
    private static Look look(String name, String mood, Object... values) {
        Map<Param, Double> grade = new EnumMap<>(Param.class);
        for (int i = 0; i < values.length; i += 2) grade.put((Param) values[i], ((Number) values[i + 1]).doubleValue());
        return new Look(name, mood, new Grade(grade), false);
    }

    private Map<String, Map<String, Double>> read() throws IOException {
        return Files.exists(file) ? Json.MAPPER.readValue(file.toFile(), SAVED) : new LinkedHashMap<>();
    }

    /** Erst die mitgelieferten, dann die eigenen. */
    synchronized List<Look> all() throws IOException {
        List<Look> out = new ArrayList<>(BUILT_IN);
        read().forEach((name, values) -> out.add(new Look(name, MINE, grade(values), true)));
        return out;
    }

    /** Regler, die diese Version nicht kennt, zaehlen nicht. */
    private static Grade grade(Map<String, Double> values) {
        Map<Param, Double> out = new EnumMap<>(Param.class);
        for (Param p : Param.values()) if (values.get(p.name()) != null) out.put(p, values.get(p.name()));
        return new Grade(out);
    }

    /** Die mitgelieferten lassen sich nicht ueberschreiben. */
    static boolean taken(String name) {
        return BUILT_IN.stream().anyMatch(l -> l.name().equalsIgnoreCase(name));
    }

    /** Speichert einen eigenen Look; einer mit demselben Namen wird ersetzt. */
    synchronized Look save(String name, Grade grade) throws IOException {
        Map<String, Map<String, Double>> all = read();
        Map<String, Double> values = new LinkedHashMap<>();
        grade.values().forEach((p, v) -> values.put(p.name(), v));
        all.put(name, values);
        Json.write(file, all);
        return new Look(name, MINE, grade, true);
    }

    synchronized void delete(String name) throws IOException {
        Map<String, Map<String, Double>> all = read();
        if (all.remove(name) != null) Json.write(file, all);
    }
}
