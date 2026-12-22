package dev.gimbal.media;

import dev.gimbal.media.Ffmpeg.Info;
import dev.gimbal.media.ImageOps.Box;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Eine Videobearbeitung ohne Oberflaeche: was geaendert ist. Hier laeuft nichts; {@link VideoPlan} macht daraus einen
 * FFmpeg-Aufruf. Zeiten sind Millisekunden, wo nichts anderes steht.
 */
final class VideoEdit {
    static final double MIN_SPEED = 0.25;
    static final double MAX_SPEED = 4;

    /**
     * Musik unter dem ganzen Video; ist sie kuerzer, beginnt sie von vorn.
     *
     * @param skip so viele Sekunden der Musik sind am Anfang schon vorbei
     */
    record Music(Path file, double decibels, double skip) {}

    /** @param music null = keine */
    record Audio(boolean muted, double decibels, SoundEffects effects, Music music) {
        static final Audio ORIGINAL = new Audio(false, 0, SoundEffects.NONE, null);

        Audio mute(boolean on) {
            return new Audio(on, decibels, effects, music);
        }

        Audio louder(double db) {
            return new Audio(muted, db, effects, music);
        }

        Audio with(SoundEffects next) {
            return new Audio(muted, decibels, next, music);
        }

        Audio with(Music next) {
            return new Audio(muted, decibels, effects, next);
        }
    }

    /** Ein- und Ausblenden in Schwarz und Stille, in Sekunden des fertigen Videos. */
    record Fade(double in, double out) {
        static final Fade NONE = new Fade(0, 0);
    }

    /**
     * Mehr herausholen, als aufgenommen wurde.
     *
     * @param side so viele Bildpunkte soll die kuerzere Seite mindestens haben; 0 = wie sie ist
     * @param fps  so viele Bilder je Sekunde soll das fertige Video haben; 0 = wie es ist
     */
    record Boost(int side, double fps) {
        static final Boost NONE = new Boost(0, 0);
    }

    /**
     * Ein Stueck der Quelle mit eigenem Tempo, etwa Zeitlupe; from und to in Millisekunden der Quelle. So bleibt es an
     * seiner Stelle im Film, auch wenn davor geschnitten wird. Das Tempo des ganzen Videos gilt zusaetzlich.
     */
    record Pace(long from, long to, double speed) {}

    /**
     * Ein zweites Video im Bild, etwa ein Gesicht in der Ecke. from und to in der Quelle des Films, wie bei Titeln.
     *
     * @param corner 0 oben links, 1 oben rechts, 2 unten links, 3 unten rechts
     * @param width  Anteil an der Breite des Bildes
     */
    record Inset(Path file, long from, long to, int corner, double width) {
        boolean shows(long source) {
            return source >= from && source < to;
        }

        Inset at(int where) {
            return new Inset(file, from, to, where, width);
        }

        Inset sized(double share) {
            return new Inset(file, from, to, corner, share);
        }
    }

    /** Ein Stueck des Schnitts mit einem Tempo: der Baustein fuer FFmpeg. from und to in der Quelle. */
    record Segment(long from, long to, double factor) {
        long length() {
            return to - from;
        }
    }

    /**
     * @param crop   Ausschnitt im ungedrehten Bild, null = alles
     * @param turns  Vierteldrehungen im Uhrzeigersinn, 0 bis 3
     * @param steady verwackelte Aufnahmen beruhigen
     */
    record State(CutList cuts, Box crop, int turns, double speed, Style style, boolean steady, Audio audio, List<Title> titles, Fade fade, Boost boost,
                 List<Pace> paces, List<Inset> insets) {
        State {
            titles = List.copyOf(titles);
            paces = List.copyOf(paces);
            insets = List.copyOf(insets);
        }

        static State of(CutList cuts) {
            return new State(cuts, null, 0, 1, Style.NONE, false, Audio.ORIGINAL, List.of(), Fade.NONE, Boost.NONE, List.of(), List.of());
        }

        State with(CutList now) {
            return new State(now, crop, turns, speed, style, steady, audio, titles, fade, boost, paces, insets);
        }

        State cropped(Box box) {
            return new State(cuts, box, turns, speed, style, steady, audio, titles, fade, boost, paces, insets);
        }

        State turned() {
            return new State(cuts, crop, (turns + 1) % 4, speed, style, steady, audio, titles, fade, boost, paces, insets);
        }

        State faster(double factor) {
            return new State(cuts, crop, turns, factor, style, steady, audio, titles, fade, boost, paces, insets);
        }

        State with(Style next) {
            return new State(cuts, crop, turns, speed, next, steady, audio, titles, fade, boost, paces, insets);
        }

        State steady(boolean on) {
            return new State(cuts, crop, turns, speed, style, on, audio, titles, fade, boost, paces, insets);
        }

        State with(Audio next) {
            return new State(cuts, crop, turns, speed, style, steady, next, titles, fade, boost, paces, insets);
        }

        State with(List<Title> next) {
            return new State(cuts, crop, turns, speed, style, steady, audio, next, fade, boost, paces, insets);
        }

        State with(Fade next) {
            return new State(cuts, crop, turns, speed, style, steady, audio, titles, next, boost, paces, insets);
        }

        State with(Boost next) {
            return new State(cuts, crop, turns, speed, style, steady, audio, titles, fade, next, paces, insets);
        }

        /** Nur Anfang oder Ende gekuerzt: Das geht ohne neues Kodieren, in Sekunden und ohne Verlust. */
        boolean onlyTrimmed() {
            return cuts.pieces().size() == 1 && equals(of(cuts).with(Audio.ORIGINAL.mute(audio.muted())));
        }

        double seconds() {
            return outSeconds(cuts.length());
        }

        /** Ein Stueck der Quelle bekommt ein eigenes Tempo; 1 = wieder normal. Ueberlappendes wird ersetzt. */
        State paced(long from, long to, double factor) {
            if (to <= from) return this;
            List<Pace> next = new ArrayList<>();
            for (Pace p : paces) {
                if (p.to() <= from || p.from() >= to) next.add(p);
                else {
                    if (p.from() < from) next.add(new Pace(p.from(), from, p.speed()));
                    if (p.to() > to) next.add(new Pace(to, p.to(), p.speed()));
                }
            }
            if (Double.compare(factor, 1) != 0) next.add(new Pace(from, to, factor));
            next.sort(java.util.Comparator.comparingLong(Pace::from));
            // Nebeneinander mit gleichem Tempo: eins
            List<Pace> joined = new ArrayList<>();
            for (Pace p : next) {
                int last = joined.size() - 1;
                if (last >= 0 && joined.get(last).to() == p.from() && Double.compare(joined.get(last).speed(), p.speed()) == 0) {
                    joined.set(last, new Pace(joined.get(last).from(), p.to(), p.speed()));
                } else {
                    joined.add(p);
                }
            }
            return new State(cuts, crop, turns, speed, style, steady, audio, titles, fade, boost, joined, insets);
        }

        /** Tempo an dieser Stelle der Quelle, ohne das des ganzen Videos. */
        double factorAt(long source) {
            for (Pace p : paces) if (source >= p.from() && source < p.to()) return p.speed();
            return 1;
        }

        /** Die Stuecke des Schnitts, an den Grenzen der Tempi geteilt. */
        List<Segment> segments() {
            List<Segment> out = new ArrayList<>();
            for (CutList.Piece piece : cuts.pieces()) {
                long at = piece.from();
                while (at < piece.to()) {
                    long end = piece.to();
                    double factor = 1;
                    for (Pace p : paces) {
                        if (at >= p.from() && at < p.to()) {
                            factor = p.speed();
                            end = Math.min(end, p.to());
                        } else if (p.from() > at) {
                            end = Math.min(end, p.from());
                        }
                    }
                    out.add(new Segment(at, end, factor));
                    at = end;
                }
            }
            return out;
        }

        /** Sekunden im fertigen Video bis zu dieser Stelle im Schnitt, mit allen Tempi. */
        double outSeconds(long position) {
            if (paces.isEmpty()) return position / 1000.0 / speed;
            double seconds = 0;
            long at = 0;
            for (Segment s : segments()) {
                if (at >= position) break;
                long part = Math.min(s.length(), position - at);
                seconds += part / 1000.0 / s.factor();
                at += s.length();
            }
            return seconds / speed;
        }

        /** Nur dieses Stueck des Schnitts, sonst genau wie im ganzen Video; fuer eine Vorschau. */
        State window(long from, long to) {
            Music m = audio.music();
            Audio shifted = m == null ? audio : audio.with(new Music(m.file(), m.decibels(), m.skip() + outSeconds(from)));
            return with(cuts.only(from, to)).with(shifted).with(new Fade(from == 0 ? fade.in() : 0, to >= cuts.length() ? fade.out() : 0));
        }

        /** Tauscht ein Bild im Bild aus. @param old null = ein neues. @param next null = loeschen */
        State inset(Inset old, Inset next) {
            List<Inset> all = new ArrayList<>(insets);
            int at = old == null ? all.size() : all.indexOf(old);
            if (at < 0) return this;
            if (old != null) all.remove(at);
            if (next != null) all.add(at, next);
            return new State(cuts, crop, turns, speed, style, steady, audio, titles, fade, boost, paces, all);
        }

        /** Tauscht einen Titel aus. @param old null = ein neuer. @param next null = loeschen */
        State titled(Title old, Title next) {
            List<Title> all = new ArrayList<>(titles);
            int at = old == null ? all.size() : all.indexOf(old);
            if (at < 0) return this;
            if (old != null) all.remove(at);
            if (next != null) all.add(at, next);
            return with(all);
        }
    }

    final Info info;
    final History<State> history;

    VideoEdit(Info info) {
        this.info = info;
        history = new History<>(State.of(CutList.whole(info.millis())));
    }

    State now() {
        return history.now();
    }

    long length() {
        return now().cuts().length();
    }

    /** Ein neuer Stand, wenn sich wirklich etwas aendert. */
    void set(State next) {
        set(next, false);
    }

    /** @param amend aendert den jetzigen Stand, statt einen neuen anzulegen; fuer Regler, an denen noch gezogen wird */
    void set(State next, boolean amend) {
        if (next.cuts().length() == 0 || next.equals(now())) return;
        if (amend) history.amend(next);
        else history.push(next);
    }
}
