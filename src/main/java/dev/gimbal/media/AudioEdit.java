package dev.gimbal.media;

import dev.gimbal.media.CutList.Piece;

import com.sun.nio.file.ExtendedOpenOption;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Eine Tonbearbeitung ohne Oberflaeche. Die Aufnahme bleibt, wie sie ist; gemerkt werden nur Schnitte, Blenden,
 * Lautstaerke und Teilungen. Abspielen und Speichern lesen durch denselben {@link Take}, man hoert also genau das,
 * was in die Datei kommt.
 */
final class AudioEdit {
    /** So laut ist gesprochener Ton im Netz ueblich, in LUFS. */
    static final double TARGET_LOUDNESS = -16;
    /** Hoechster Ausschlag nach dem Angleichen, in dB; etwas Luft, damit nichts uebersteuert. */
    static final double CEILING = -1;
    private static final int RELEASE_TRIES = 40;
    /** Leiser gilt als Stille, in dB. */
    static final double SILENCE = -45;

    /** Eine Blende ueber einen Bereich der Quelle. */
    record Fade(long from, long to, boolean in) {
        double gain(long frame) {
            if (frame < from || frame >= to) return 1;
            double done = (frame - from) / (double) (to - from);
            return in ? done : 1 - done;
        }
    }

    /** @param splits Stellen in der Quelle, an denen die Aufnahme in Dateien geteilt wird */
    record State(CutList cuts, double decibels, List<Fade> fades, List<Long> splits) {
        State {
            fades = List.copyOf(fades);
            splits = splits.stream().sorted().distinct().toList();
        }

        State with(CutList now) {
            return new State(now, decibels, fades, splits);
        }

        State louder(double db) {
            return new State(cuts, db, fades, splits);
        }
    }

    final Sound sound;
    final History<State> history;

    AudioEdit(Sound sound) {
        this.sound = sound;
        history = new History<>(new State(CutList.whole(sound.frames()), 0, List.of(), List.of()));
    }

    State now() {
        return history.now();
    }

    long length() {
        return now().cuts().length();
    }

    Take take() {
        return new Take(sound, now());
    }

    // ---------------------------------------------------------------- Bearbeiten; alle Stellen im Schnitt

    /** @return false, wenn danach nichts uebrig waere */
    boolean delete(long from, long to) {
        CutList left = now().cuts().without(from, to);
        if (left.length() == 0) return false;
        if (!left.equals(now().cuts())) history.push(now().with(left));
        return true;
    }

    void keep(long from, long to) {
        CutList left = now().cuts().only(from, to);
        if (left.length() > 0 && !left.equals(now().cuts())) history.push(now().with(left));
    }

    void fade(long from, long to, boolean in) {
        if (to <= from) return;
        List<Fade> fades = new ArrayList<>(now().fades());
        fades.add(new Fade(now().cuts().source(from), now().cuts().source(to - 1) + 1, in));
        history.push(new State(now().cuts(), now().decibels(), fades, now().splits()));
    }

    /** Setzt eine Teilung oder nimmt sie wieder weg. */
    void split(long position) {
        if (position <= 0 || position >= length()) return;
        long at = now().cuts().source(position);
        List<Long> splits = new ArrayList<>(now().splits());
        if (!splits.remove((Long) at)) splits.add(at);
        history.push(new State(now().cuts(), now().decibels(), now().fades(), splits));
    }

    void volume(double decibels) {
        if (decibels != now().decibels()) history.push(now().louder(decibels));
    }

    /** Die Teile zwischen den Teilungen, jeder mit seinem eigenen Schnitt. */
    List<State> parts() {
        State s = now();
        List<State> out = new ArrayList<>();
        long start = 0;
        for (long position : splitPositions()) {
            out.add(s.with(s.cuts().only(start, position)));
            start = position;
        }
        out.add(s.with(s.cuts().only(start, length())));
        return out;
    }

    /** Teilungen als Stellen im Schnitt; was herausgeschnitten ist, zaehlt nicht mehr. */
    List<Long> splitPositions() {
        List<Long> out = new ArrayList<>();
        for (long split : now().splits()) {
            long at = 0;
            for (Piece p : now().cuts().pieces()) {
                if (split >= p.from() && split < p.to() && at + split - p.from() > 0) out.add(at + split - p.from());
                at += p.length();
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- Messen; blockiert

    /** Um wie viel dB lauter oder leiser, damit die Aufnahme ueblich laut ist, ohne zu uebersteuern. NaN = nur Stille. */
    static double normalizing(Sound sound, State state) {
        Take raw = new Take(sound, state.louder(0));
        double loudness = Loudness.of(raw);
        if (Double.isInfinite(loudness)) return Double.NaN;
        double headroom = CEILING - 20 * Math.log10(raw.peak());
        return Math.min(TARGET_LOUDNESS - loudness, headroom);
    }

    /** Kuerzt Pausen, die laenger als longest Sekunden sind, auf diese Laenge; gekuerzt wird in der Mitte. */
    static CutList shortenPauses(Sound sound, State state, double longest) {
        Take take = new Take(sound, state);
        long keep = Math.round(longest * sound.rate());
        int window = Math.max(1, Math.round(sound.rate() / 100));
        double limit = Math.pow(10, SILENCE / 20);
        CutList cuts = state.cuts();
        long removed = 0;
        long quietSince = -1;
        long length = take.length();
        for (long at = 0; at <= length; at += window) {
            boolean quiet = at < length && take.peak(at, Math.min(length, at + window)) < limit;
            if (quiet && quietSince < 0) quietSince = at;
            if (quiet || quietSince < 0) continue;
            long extra = Math.min(at, length) - quietSince - keep;
            if (extra > 0) {
                long from = quietSince + keep / 2 - removed;
                cuts = cuts.without(from, from + extra);
                removed += extra;
            }
            quietSince = -1;
        }
        if (quietSince >= 0 && length - quietSince > keep) cuts = cuts.without(quietSince + keep / 2 - removed, length - keep / 2 - removed);
        return cuts;
    }

    // ---------------------------------------------------------------- Speichern

    /** Schreibt eine WAV-Datei. Stueckweise, damit auch lange Aufnahmen nicht doppelt im Speicher liegen. */
    static void write(Sound sound, State state, Path target) throws IOException {
        Path temp = Files.createTempFile(ImageFiles.folder(target), ".gimbal-", ".tmp");
        try {
            Take take = new Take(sound, state);
            AudioFormat format = sound.format();
            try (AudioInputStream in = new AudioInputStream(new Bytes(take, format), format, take.length())) {
                AudioSystem.write(in, AudioFileFormat.Type.WAVE, temp.toFile());
            }
            release(target);
            ImageFiles.replace(target, temp);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /**
     * JavaFX gibt eine abgespielte Datei auch nach dispose() erst frei, wenn die Speicherbereinigung laeuft; unter Windows
     * laesst sie sich bis dahin nicht ersetzen. Stoesst sie an und wartet kurz. Klappt es nicht, meldet das Ersetzen den Grund.
     */
    @SuppressWarnings("PMD.DoNotCallGarbageCollectionExplicitly") // der einzige Weg, siehe oben
    private static void release(Path file) {
        if (File.separatorChar != '\\') return; // anderswo sperrt eine offene Datei nichts
        for (int i = 0; i < RELEASE_TRIES && Files.exists(file); i++) {
            try {
                // Nur exklusiv: Sonst gelingt das Oeffnen, obwohl sich die Datei noch nicht ersetzen laesst
                FileChannel.open(file, StandardOpenOption.WRITE, ExtendedOpenOption.NOSHARE_READ, ExtendedOpenOption.NOSHARE_WRITE, ExtendedOpenOption.NOSHARE_DELETE).close();
                return;
            } catch (IOException e) {
                System.gc();
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static final class Bytes extends InputStream {
        private static final int CHUNK = 8192;
        private final Take take;
        private final AudioFormat format;
        private byte[] buffer = new byte[0];
        private int used;
        private long at;

        Bytes(Take take, AudioFormat format) {
            this.take = take;
            this.format = format;
        }

        private boolean fill() {
            if (used < buffer.length) return true;
            int frames = (int) Math.min(CHUNK, take.length() - at);
            if (frames <= 0) return false;
            buffer = take.bytes(at, frames, format);
            at += frames;
            used = 0;
            return true;
        }

        @Override
        public int read() {
            return fill() ? buffer[used++] & 0xFF : -1;
        }

        @Override
        public int read(byte[] target, int offset, int length) {
            if (length == 0) return 0;
            if (!fill()) return -1;
            int n = Math.min(length, buffer.length - used);
            System.arraycopy(buffer, used, target, offset, n);
            used += n;
            return n;
        }
    }
}
