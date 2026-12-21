package dev.gimbal.media;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static dev.gimbal.media.SoundEffects.Knob.*;

/**
 * Klang als reine Zahlen, unveraenderlich, fuer Aufnahmen und fuer den Ton von Videos. {@link #filters} macht daraus
 * FFmpeg-Filter. Keiner davon aendert die Laenge.
 *
 * @param values nur was nicht 0 ist
 */
record SoundEffects(Map<Knob, Double> values) {
    static final SoundEffects NONE = new SoundEffects(Map.of());

    /** Alle Werte gehen von -1 oder 0 bis 1; 0 heisst unveraendert. */
    enum Knob {
        NOISE("Noise reduction", 0, "Takes out steady noise such as a fan or hiss"),
        RUMBLE("Remove rumble", 0, "Takes out low hum, wind and bumps"),
        ESSES("Soften S sounds", 0, "Tames sharp S and Z sounds in speech"),
        EVEN("Even out volume", 0, "Quiet parts get louder, loud parts get quieter"),
        BASS("Bass", -1, ""), MIDS("Mids", -1, ""), TREBLE("Treble", -1, ""),
        PITCH("Pitch", -1, "Higher or lower voice, the length stays"),
        ROOM("Echo", 0, "Sounds like a big room"),
        PHONE("Telephone", 0, "Only the middle tones, like a phone call");

        final String title;
        final double min;
        final String help;

        Knob(String title, double min, String help) {
            this.title = title;
            this.min = min;
            this.help = help;
        }
    }

    /** Eine fertige Einstellung mit Namen. */
    record Preset(String name, SoundEffects effects) {
        @Override
        public String toString() {
            return name;
        }
    }

    static final List<Preset> PRESETS = List.of(new Preset("Original", NONE),
            preset("Clear voice", NOISE, 0.4, RUMBLE, 0.5, ESSES, 0.3, EVEN, 0.4, MIDS, 0.2, TREBLE, 0.2),
            preset("Podcast", NOISE, 0.3, RUMBLE, 0.5, ESSES, 0.4, EVEN, 0.7, BASS, 0.25, TREBLE, 0.15),
            preset("Only noise reduction", NOISE, 0.6, RUMBLE, 0.4),
            preset("Warm", BASS, 0.35, TREBLE, -0.25),
            preset("Bright", BASS, -0.1, MIDS, 0.1, TREBLE, 0.45),
            preset("More bass", BASS, 0.7),
            preset("Big room", ROOM, 0.7),
            preset("Telephone", PHONE, 1.0, EVEN, 0.5),
            preset("Deep voice", PITCH, -0.35),
            preset("High voice", PITCH, 0.5));

    SoundEffects {
        Map<Knob, Double> clean = new EnumMap<>(Knob.class);
        values.forEach((k, v) -> {
            double inside = Math.max(k.min, Math.min(1, v));
            if (Math.abs(inside) > 1e-6) clean.put(k, inside);
        });
        values = Collections.unmodifiableMap(clean);
    }

    /** @param values abwechselnd Regler und Wert */
    private static Preset preset(String name, Object... values) {
        Map<Knob, Double> map = new EnumMap<>(Knob.class);
        for (int i = 0; i < values.length; i += 2) map.put((Knob) values[i], (Double) values[i + 1]);
        return new Preset(name, new SoundEffects(map));
    }

    double get(Knob k) {
        return values.getOrDefault(k, 0.0);
    }

    SoundEffects with(Knob k, double v) {
        Map<Knob, Double> next = new EnumMap<>(Knob.class);
        next.putAll(values);
        next.put(k, v);
        return new SoundEffects(next);
    }

    boolean none() {
        return values.isEmpty();
    }

    /**
     * Erst saeubern, dann den Klang formen, zuletzt Raum und Begrenzer.
     *
     * @param rate Abtastrate des Tons, in Hertz
     */
    List<String> filters(int rate) {
        List<String> f = new ArrayList<>();
        if (none()) return f;
        if (get(RUMBLE) > 0) f.add(text("highpass=f=%.0f", 40 + 80 * get(RUMBLE)));
        if (get(NOISE) > 0) f.add(text("afftdn=nr=%.1f:nf=%.1f:tn=1", 6 + 24 * get(NOISE), -50 + 20 * get(NOISE)));
        if (get(ESSES) > 0) f.add(text("deesser=i=%.2f", get(ESSES)));
        if (get(BASS) != 0) f.add(text("bass=g=%.1f:f=110", 12 * get(BASS)));
        if (get(MIDS) != 0) f.add(text("equalizer=f=1200:t=q:w=0.8:g=%.1f", 9 * get(MIDS)));
        if (get(TREBLE) != 0) f.add(text("treble=g=%.1f:f=%.0f", 12 * get(TREBLE), Math.min(6000, rate * 0.4)));
        if (get(PHONE) > 0) {
            f.add(text("highpass=f=%.0f", 20 + 280 * get(PHONE)));
            f.add(text("lowpass=f=%.0f", Math.min(rate * 0.45, 16_000 - 12_600 * get(PHONE))));
        }
        if (get(EVEN) > 0) {
            f.add(text("acompressor=threshold=%.1fdB:ratio=%.1f:attack=10:release=200:makeup=%.2f", -14 - 14 * get(EVEN), 2 + 4 * get(EVEN), 1 + 1.5 * get(EVEN)));
        }
        if (get(PITCH) != 0) {
            // Schneller abspielen macht hoeher; danach wieder auf die alte Laenge bringen
            double factor = Math.pow(2, get(PITCH));
            f.add(text("asetrate=%.0f,aresample=%.0f,atempo=%.6f", rate * factor, (double) rate, 1 / factor));
        }
        double room = get(ROOM);
        if (room > 0) f.add(text("aecho=0.9:0.9:37|61|97|140:%.2f|%.2f|%.2f|%.2f", 0.4 * room, 0.32 * room, 0.24 * room, 0.18 * room));
        f.add("alimiter=limit=0.97:level=disabled:latency=1");
        return f;
    }

    private static String text(String format, Object... values) {
        return String.format(Locale.ROOT, format, values);
    }
}
