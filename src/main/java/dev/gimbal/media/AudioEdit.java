package dev.gimbal.media;

import dev.gimbal.media.CutList.Piece;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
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

    /**
     * Alle Stellen zaehlen in der Aufnahme mit Klang und Tempo, also in der, die man hoert.
     *
     * @param splits Stellen, an denen die Aufnahme in Dateien geteilt wird
     */
    record State(CutList cuts, double decibels, List<Fade> fades, List<Long> splits, SoundEffects effects, double speed) {
        State {
            fades = List.copyOf(fades);
            splits = splits.stream().sorted().distinct().toList();
        }

        State with(CutList now) {
            return new State(now, decibels, fades, splits, effects, speed);
        }

        State louder(double db) {
            return new State(cuts, db, fades, splits, effects, speed);
        }

        State with(SoundEffects next) {
            return new State(cuts, decibels, fades, splits, next, speed);
        }

        /** Anderes Tempo: Alle Stellen ruecken zusammen oder auseinander. @param frames so lang ist die Aufnahme dann */
        State faster(double factor, long frames) {
            double f = speed / factor;
            CutList moved = new CutList(cuts.pieces().stream().map(p -> new Piece(at(p.from(), f, frames), at(p.to(), f, frames))).toList());
            return new State(moved, decibels, fades.stream().map(x -> new Fade(at(x.from(), f, frames), at(x.to(), f, frames), x.in())).toList(),
                    splits.stream().map(s -> at(s, f, frames)).toList(), effects, factor);
        }

        private static long at(long frame, double factor, long frames) {
            return Math.min(frames, Math.round(frame * factor));
        }
    }

    /** Wie in der Datei. */
    final Sound sound;
    /** Mit Klang und Tempo, passend zu {@link #heardAs}. */
    private Sound heard;
    private State heardAs;
    final History<State> history;

    AudioEdit(Sound sound) {
        this.sound = sound;
        history = new History<>(new State(CutList.whole(sound.frames()), 0, List.of(), List.of(), SoundEffects.NONE, 1));
        heard = sound;
    }

    State now() {
        return history.now();
    }

    long length() {
        return now().cuts().length();
    }

    Take take() {
        return new Take(heard, now());
    }

    /** Die Aufnahme mit Klang und Tempo des jetzigen Stands. */
    Sound heard() {
        return heard;
    }

    /** True, wenn {@link #heard} auch zu diesem Stand passt; sonst muss erst gerechnet werden. */
    boolean fits(State s) {
        boolean plain = heardAs == null;
        return s.effects().equals(plain ? SoundEffects.NONE : heardAs.effects()) && Double.compare(s.speed(), plain ? 1 : heardAs.speed()) == 0;
    }

    /** Ab jetzt gilt diese Fassung. Danach muss der Stand auf einen wechseln, zu dem sie passt. */
    void hear(Sound next, State as) {
        heard = next;
        heardAs = as;
    }

    /** So viele Werte hat die Aufnahme in diesem Tempo. */
    long frames(double speed) {
        return Math.max(1, Math.round(sound.frames() / speed));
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
        history.push(new State(now().cuts(), now().decibels(), fades, now().splits(), now().effects(), now().speed()));
    }

    /** Setzt eine Teilung oder nimmt sie wieder weg. */
    void split(long position) {
        if (position <= 0 || position >= length()) return;
        long at = now().cuts().source(position);
        List<Long> splits = new ArrayList<>(now().splits());
        if (!splits.remove((Long) at)) splits.add(at);
        history.push(new State(now().cuts(), now().decibels(), now().fades(), splits, now().effects(), now().speed()));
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
            MediaFiles.replace(target, temp);
        } finally {
            Files.deleteIfExists(temp);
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
