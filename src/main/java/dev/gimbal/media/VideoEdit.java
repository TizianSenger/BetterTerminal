package dev.gimbal.media;

import dev.gimbal.media.CutList.Piece;
import dev.gimbal.media.Ffmpeg.Info;
import dev.gimbal.media.ImageOps.Box;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Eine Videobearbeitung ohne Oberflaeche: was geaendert ist, und der FFmpeg-Aufruf, der es ausfuehrt. Hier laeuft
 * nichts, es entstehen nur Argumente. Zeiten sind Millisekunden.
 */
final class VideoEdit {
    static final double MIN_SPEED = 0.5;
    static final double MAX_SPEED = 4;
    private static final int SOUND_BITS = 128_000;
    /** Bits je Bildpunkt; damit sieht H.264 auch bei Schrift in Bildschirmaufnahmen sauber aus. */
    private static final double BITS_PER_PIXEL = 0.12;
    private static final long MIN_BITS = 100_000;

    enum Preset {
        ORIGINAL("MP4, good quality", "mp4"), SMALL("MP4, small for chat and email", "mp4"), GIF("GIF, without sound", "gif"),
        MP3("Sound only (MP3)", "mp3"), WAV("Sound only (WAV)", "wav");

        private final String title;
        final String extension;

        Preset(String title, String extension) {
            this.title = title;
            this.extension = extension;
        }

        boolean soundOnly() {
            return this == MP3 || this == WAV;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    /**
     * @param megabytes Ziel fuer {@link Preset#SMALL}
     * @param width     Breite fuer {@link Preset#GIF}
     * @param exact     genau schneiden, auch wenn dafuer neu kodiert werden muss
     */
    record Output(Preset preset, double megabytes, int width, boolean exact) {
        static final Output STANDARD = new Output(Preset.ORIGINAL, 10, 640, false);
    }

    /** @param crop Ausschnitt im ungedrehten Bild, null = alles. @param turns Vierteldrehungen im Uhrzeigersinn, 0 bis 3 */
    record State(CutList cuts, Box crop, int turns, double speed, boolean muted, double decibels) {
        State with(CutList now) {
            return new State(now, crop, turns, speed, muted, decibels);
        }

        State cropped(Box box) {
            return new State(cuts, box, turns, speed, muted, decibels);
        }

        State turned() {
            return new State(cuts, crop, (turns + 1) % 4, speed, muted, decibels);
        }

        State faster(double factor) {
            return new State(cuts, crop, turns, factor, muted, decibels);
        }

        State sound(boolean off, double db) {
            return new State(cuts, crop, turns, speed, off, db);
        }

        /** Nur Anfang oder Ende gekuerzt: Das geht ohne neues Kodieren, in Sekunden und ohne Verlust. */
        boolean onlyTrimmed() {
            return cuts.pieces().size() == 1 && crop == null && turns == 0 && Double.compare(speed, 1) == 0 && Double.compare(decibels, 0) == 0;
        }

        double seconds() {
            return cuts.length() / 1000.0 / speed;
        }
    }

    final Info info;
    final History<State> history;

    VideoEdit(Info info) {
        this.info = info;
        history = new History<>(new State(CutList.whole(Math.max(1, Math.round(info.seconds() * 1000))), null, 0, 1, false, 0));
    }

    State now() {
        return history.now();
    }

    long length() {
        return now().cuts().length();
    }

    /** Ein neuer Stand, wenn sich wirklich etwas aendert. */
    void set(State next) {
        if (next.cuts().length() > 0 && !next.equals(now())) history.push(next);
    }

    // ---------------------------------------------------------------- FFmpeg

    /** Schnelles Kuerzen: vorhandene Bilder kopieren statt neu zu kodieren. Schneidet nur an Schluesselbildern. */
    static boolean fast(State s, Output out) {
        return out.preset() == Preset.ORIGINAL && !out.exact() && s.onlyTrimmed();
    }

    static List<String> export(Info info, State s, Output out, Path source, Path target) {
        boolean sound = info.sound() && !s.muted();
        List<String> a = new ArrayList<>();
        if (fast(s, out)) {
            Piece p = s.cuts().pieces().get(0);
            a.addAll(List.of("-ss", time(p.from()), "-i", source.toString(), "-t", time(p.length()), "-map", "0:v:0"));
            if (sound) a.addAll(List.of("-map", "0:a:0"));
            a.addAll(List.of("-c", "copy", "-movflags", "+faststart", "-f", "mp4", target.toString()));
            return a;
        }
        Preset preset = out.preset();
        boolean picture = !preset.soundOnly();
        boolean tone = preset.soundOnly() || sound && preset != Preset.GIF;
        a.addAll(List.of("-i", source.toString(), "-filter_complex", filter(s, out, picture, tone)));
        if (picture) a.addAll(List.of("-map", "[v]"));
        if (tone) a.addAll(List.of("-map", "[a]"));
        switch (preset) {
            case ORIGINAL, SMALL -> {
                a.addAll(List.of("-c:v", "libopenh264", "-b:v", String.valueOf(bits(info, s, out, tone)), "-pix_fmt", "yuv420p"));
                if (tone) a.addAll(List.of("-c:a", "aac", "-b:a", String.valueOf(SOUND_BITS)));
                a.addAll(List.of("-movflags", "+faststart", "-f", "mp4"));
            }
            case GIF -> a.addAll(List.of("-loop", "0", "-f", "gif"));
            case MP3 -> a.addAll(List.of("-c:a", "libmp3lame", "-q:a", "2", "-f", "mp3"));
            case WAV -> a.addAll(List.of("-c:a", "pcm_s16le", "-f", "wav"));
        }
        a.add(target.toString());
        return a;
    }

    /** Jedes Stueck einzeln ausschneiden, aneinanderhaengen, dann Bild und Ton veraendern. */
    private static String filter(State s, Output out, boolean picture, boolean tone) {
        StringBuilder f = new StringBuilder();
        List<Piece> pieces = s.cuts().pieces();
        StringBuilder joined = new StringBuilder();
        for (int i = 0; i < pieces.size(); i++) {
            String range = "start=" + time(pieces.get(i).from()) + ":end=" + time(pieces.get(i).to());
            if (picture) {
                f.append("[0:v:0]trim=").append(range).append(",setpts=PTS-STARTPTS[v").append(i).append("];");
                joined.append("[v").append(i).append(']');
            }
            if (tone) {
                f.append("[0:a:0]atrim=").append(range).append(",asetpts=PTS-STARTPTS[a").append(i).append("];");
                joined.append("[a").append(i).append(']');
            }
        }
        f.append(joined).append("concat=n=").append(pieces.size()).append(":v=").append(picture ? 1 : 0).append(":a=").append(tone ? 1 : 0);
        f.append(picture ? "[cv]" : "").append(tone ? "[ca]" : "");
        if (picture) f.append(";[cv]").append(pictureFilter(s, out)).append("[v]");
        if (tone) f.append(";[ca]").append(soundFilter(s)).append("[a]");
        return f.toString();
    }

    private static String pictureFilter(State s, Output out) {
        List<String> f = new ArrayList<>(shape(s));
        if (Double.compare(s.speed(), 1) != 0) f.add("setpts=PTS/" + number(s.speed()));
        if (out.preset() == Preset.GIF) {
            // Eigene Farbtabelle, sonst werden aus Farbverlaeufen Streifen
            f.add("fps=12");
            f.add("scale='min(" + out.width() + ",iw)':-2:flags=lanczos");
            f.add("split[p][q];[p]palettegen=stats_mode=diff[t];[q][t]paletteuse=dither=bayer:bayer_scale=4");
        } else {
            f.add("scale=trunc(iw/2)*2:trunc(ih/2)*2"); // H.264 kennt nur gerade Seiten
        }
        return String.join(",", f);
    }

    private static List<String> shape(State s) {
        List<String> f = new ArrayList<>();
        Box c = s.crop();
        if (c != null) f.add("crop=" + c.width() + ":" + c.height() + ":" + c.x() + ":" + c.y());
        switch (s.turns()) {
            case 1 -> f.add("transpose=clock");
            case 2 -> f.add("hflip,vflip");
            case 3 -> f.add("transpose=cclock");
            default -> { }
        }
        return f;
    }

    private static String soundFilter(State s) {
        return "volume=" + number(s.decibels()) + "dB,atempo=" + number(s.speed());
    }

    static long bits(Info info, State s, Output out, boolean tone) {
        double pixels = s.crop() == null ? (double) info.width() * info.height() : (double) s.crop().width() * s.crop().height();
        long good = Math.max(500_000, Math.round(pixels * Math.min(60, info.fps()) * BITS_PER_PIXEL));
        if (out.preset() != Preset.SMALL) return good;
        // Etwas Luft fuer den Rahmen der Datei; groesser als in guter Qualitaet muss sie nie werden
        double total = out.megabytes() * 8_000_000 * 0.93 / Math.max(0.1, s.seconds());
        return Math.max(MIN_BITS, Math.min(good, Math.round(total - (tone ? SOUND_BITS : 0))));
    }

    /** Ein einzelnes Bild, so zugeschnitten und gedreht wie das Video. @param position in der Quelle */
    static List<String> still(State s, long position, Path source, Path target) {
        List<String> a = new ArrayList<>(List.of("-ss", time(position), "-i", source.toString(), "-frames:v", "1"));
        List<String> shape = shape(s);
        if (!shape.isEmpty()) a.addAll(List.of("-vf", String.join(",", shape)));
        a.addAll(List.of("-f", "image2", "-update", "1", "-c:v", "png", target.toString()));
        return a;
    }

    /** Eine kleine Kopie, die JavaFX abspielen kann. */
    static List<String> preview(Info info, Path source, Path target) {
        List<String> a = new ArrayList<>(List.of("-i", source.toString()));
        if (info.video()) {
            a.addAll(List.of("-map", "0:v:0", "-map", "0:a:0?", "-vf", "scale='min(1280,iw)':-2,scale=trunc(iw/2)*2:trunc(ih/2)*2",
                    "-c:v", "libopenh264", "-b:v", "2500k", "-g", "30", "-pix_fmt", "yuv420p", "-c:a", "aac", "-ac", "2", "-f", "mp4", target.toString()));
        } else {
            a.addAll(List.of("-map", "0:a:0", "-c:a", "pcm_s16le", "-f", "wav", target.toString()));
        }
        return a;
    }

    /** Vorschaubilder nebeneinander in einem Bild. */
    static List<String> strip(Info info, int count, int height, Path source, Path target) {
        double every = Math.max(0.04, info.seconds() / count);
        return List.of("-i", source.toString(), "-an", "-vf", "fps=1/" + number(every) + ",scale=-2:" + height + ",tile=" + count + "x1",
                "-frames:v", "1", "-f", "image2", "-update", "1", "-c:v", "png", target.toString());
    }

    /** Der Befehl zum Kopieren, mit Anfuehrungszeichen, wo sie noetig sind. */
    static String command(List<String> arguments) {
        StringBuilder out = new StringBuilder("ffmpeg");
        for (String a : arguments) out.append(' ').append(a.matches("[\\w.:/\\\\+=-]+") ? a : '"' + a + '"');
        return out.toString();
    }

    private static String time(long millis) {
        return String.format(Locale.ROOT, "%.3f", millis / 1000.0);
    }

    private static String number(double value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }
}
