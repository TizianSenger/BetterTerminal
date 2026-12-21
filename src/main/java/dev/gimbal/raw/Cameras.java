package dev.gimbal.raw;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Wie die Farbfilter der Kameras Farben sehen. Nur DNG bringt das selbst mit. */
final class Cameras {
    /** @param matrix von XYZ in die Farben der Kamera, Zeile fuer Zeile. @param white 0 = unbekannt */
    record Camera(String maker, String model, double white, double[] matrix) {}

    /** In Amerika heissen viele Canon-Kameras anders. */
    private static final Map<String, String> ALIASES = Map.ofEntries(Map.entry("rebel xt", "350d"), Map.entry("rebel xti", "400d"),
            Map.entry("rebel xsi", "450d"), Map.entry("rebel xs", "1000d"), Map.entry("rebel t1i", "500d"), Map.entry("rebel t2i", "550d"),
            Map.entry("rebel t3i", "600d"), Map.entry("rebel t3", "1100d"), Map.entry("rebel t4i", "650d"), Map.entry("rebel t5i", "700d"),
            Map.entry("rebel t5", "1200d"), Map.entry("rebel sl1", "100d"), Map.entry("rebel t6i", "750d"), Map.entry("rebel t6s", "760d"),
            Map.entry("rebel t6", "1300d"), Map.entry("rebel t7i", "800d"), Map.entry("rebel sl2", "200d"), Map.entry("rebel t7", "1500d"));

    private static final List<Camera> ALL = load();

    private Cameras() {}

    private static List<Camera> load() {
        List<Camera> out = new ArrayList<>();
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(Cameras.class.getResourceAsStream("cameras.txt"), StandardCharsets.UTF_8))) {
            for (String line = lines.readLine(); line != null; line = lines.readLine()) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] p = line.split("\\|");
                out.add(new Camera(p[0].toLowerCase(Locale.ROOT), p[1].toLowerCase(Locale.ROOT), Double.parseDouble(p[2]),
                        Arrays.stream(p[3].split(" ")).mapToDouble(v -> Double.parseDouble(v) / 10_000).toArray()));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out;
    }

    /** Die Kamera oder, wenn sie neu ist, die aehnlichste derselben Marke; null = die Marke ist unbekannt. */
    static Camera find(String make, String model) {
        String maker = make.toLowerCase(Locale.ROOT).split("[ _]")[0];
        String name = model.toLowerCase(Locale.ROOT);
        if (name.startsWith(maker)) name = name.substring(maker.length()).strip();
        int rebel = name.indexOf("rebel");
        if (rebel >= 0) name = "eos " + ALIASES.getOrDefault(name.substring(rebel), "");
        Camera best = null;
        int most = -1;
        for (Camera c : ALL) {
            if (!c.maker.equals(maker)) continue;
            // Ein ganzer Treffer zaehlt mehr als nur ein gleicher Anfang: "d750" ist nicht "d7500"
            int same = common(c.model, name);
            int score = same == c.model.length() ? 1000 + same : same;
            if (score > most) {
                most = score;
                best = c;
            }
        }
        return best;
    }

    private static int common(String a, String b) {
        int n = 0;
        while (n < a.length() && n < b.length() && a.charAt(n) == b.charAt(n)) n++;
        return n;
    }
}
