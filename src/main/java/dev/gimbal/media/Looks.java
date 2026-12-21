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
            look("Vivid", CONTRAST, 0.25, VIBRANCE, 0.5, SATURATION, 0.1, CLARITY, 0.2),
            look("Cinematic", CONTRAST, 0.25, HIGHLIGHTS, -0.3, SHADOW_HUE, 0.52, SHADOW_TONE, 0.55, HIGHLIGHT_HUE, 0.09, HIGHLIGHT_TONE, 0.4,
                    SATURATION, -0.1, VIGNETTE, 0.25),
            look("Golden hour", TEMPERATURE, 0.4, EXPOSURE, 0.05, SHADOWS, 0.2, HIGHLIGHT_HUE, 0.11, HIGHLIGHT_TONE, 0.45, VIBRANCE, 0.25),
            look("Cold", TEMPERATURE, -0.4, CONTRAST, 0.15, SHADOW_HUE, 0.6, SHADOW_TONE, 0.35, SATURATION, -0.15),
            look("Vintage", FADE, 0.6, TEMPERATURE, 0.2, SATURATION, -0.25, SHADOW_HUE, 0.45, SHADOW_TONE, 0.25, HIGHLIGHT_HUE, 0.12,
                    HIGHLIGHT_TONE, 0.4, GRAIN, 0.3, VIGNETTE, 0.3),
            look("Faded film", FADE, 0.9, CONTRAST, -0.1, SATURATION, -0.2, HIGHLIGHTS, -0.2, GRAIN, 0.2),
            look("Pastel", CONTRAST, -0.3, EXPOSURE, 0.12, SHADOWS, 0.35, FADE, 0.35, VIBRANCE, 0.15),
            look("Forest", GREEN_HUE, 0.25, GREEN_SATURATION, -0.25, GREEN_LIGHTNESS, -0.25, YELLOW_HUE, 0.3, YELLOW_SATURATION, -0.3,
                    SHADOW_HUE, 0.4, SHADOW_TONE, 0.3, CONTRAST, 0.15),
            look("Ocean", BLUE_SATURATION, 0.35, AQUA_SATURATION, 0.35, AQUA_HUE, 0.2, ORANGE_LIGHTNESS, 0.1, TEMPERATURE, -0.12, VIBRANCE, 0.2),
            look("Night city", TEMPERATURE, -0.2, TINT, 0.25, CONTRAST, 0.3, SHADOW_HUE, 0.68, SHADOW_TONE, 0.5, HIGHLIGHT_HUE, 0.9,
                    HIGHLIGHT_TONE, 0.4, VIBRANCE, 0.35),
            look("Black & white", SATURATION, -1, CONTRAST, 0.15),
            look("Noir", SATURATION, -1, CONTRAST, 0.7, BLACKS, -0.4, CLARITY, 0.3, VIGNETTE, 0.55, GRAIN, 0.35),
            look("Sepia", SATURATION, -1, SHADOW_HUE, 0.08, SHADOW_TONE, 0.5, HIGHLIGHT_HUE, 0.11, HIGHLIGHT_TONE, 0.65, FADE, 0.2),
            look("Clear screen", CONTRAST, 0.2, WHITES, 0.3, SHARPNESS, 0.35, CLARITY, 0.15));

    private static final TypeReference<LinkedHashMap<String, Map<String, Double>>> SAVED = new TypeReference<>() { };

    private final Path file;

    Looks(Path file) {
        this.file = file;
    }

    /** @param values abwechselnd Regler und Wert */
    private static Look look(String name, Object... values) {
        Map<Param, Double> grade = new EnumMap<>(Param.class);
        for (int i = 0; i < values.length; i += 2) grade.put((Param) values[i], ((Number) values[i + 1]).doubleValue());
        return new Look(name, new Grade(grade), false);
    }

    private Map<String, Map<String, Double>> read() throws IOException {
        return Files.exists(file) ? Json.MAPPER.readValue(file.toFile(), SAVED) : new LinkedHashMap<>();
    }

    /** Erst die mitgelieferten, dann die eigenen. */
    synchronized List<Look> all() throws IOException {
        List<Look> out = new ArrayList<>(BUILT_IN);
        read().forEach((name, values) -> out.add(new Look(name, grade(values), true)));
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
        return new Look(name, grade, true);
    }

    synchronized void delete(String name) throws IOException {
        Map<String, Map<String, Double>> all = read();
        if (all.remove(name) != null) Json.write(file, all);
    }
}
