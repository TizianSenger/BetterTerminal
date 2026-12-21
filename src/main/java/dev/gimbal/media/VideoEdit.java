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
     * @param crop   Ausschnitt im ungedrehten Bild, null = alles
     * @param turns  Vierteldrehungen im Uhrzeigersinn, 0 bis 3
     * @param steady verwackelte Aufnahmen beruhigen
     */
    record State(CutList cuts, Box crop, int turns, double speed, Style style, boolean steady, Audio audio, List<Title> titles, Fade fade, Boost boost) {
        State {
            titles = List.copyOf(titles);
        }

        static State of(CutList cuts) {
            return new State(cuts, null, 0, 1, Style.NONE, false, Audio.ORIGINAL, List.of(), Fade.NONE, Boost.NONE);
        }

        State with(CutList now) {
            return new State(now, crop, turns, speed, style, steady, audio, titles, fade, boost);
        }

        State cropped(Box box) {
            return new State(cuts, box, turns, speed, style, steady, audio, titles, fade, boost);
        }

        State turned() {
            return new State(cuts, crop, (turns + 1) % 4, speed, style, steady, audio, titles, fade, boost);
        }

        State faster(double factor) {
            return new State(cuts, crop, turns, factor, style, steady, audio, titles, fade, boost);
        }

        State with(Style next) {
            return new State(cuts, crop, turns, speed, next, steady, audio, titles, fade, boost);
        }

        State steady(boolean on) {
            return new State(cuts, crop, turns, speed, style, on, audio, titles, fade, boost);
        }

        State with(Audio next) {
            return new State(cuts, crop, turns, speed, style, steady, next, titles, fade, boost);
        }

        State with(List<Title> next) {
            return new State(cuts, crop, turns, speed, style, steady, audio, next, fade, boost);
        }

        State with(Fade next) {
            return new State(cuts, crop, turns, speed, style, steady, audio, titles, next, boost);
        }

        State with(Boost next) {
            return new State(cuts, crop, turns, speed, style, steady, audio, titles, fade, next);
        }

        /** Nur Anfang oder Ende gekuerzt: Das geht ohne neues Kodieren, in Sekunden und ohne Verlust. */
        boolean onlyTrimmed() {
            return cuts.pieces().size() == 1 && equals(of(cuts).with(Audio.ORIGINAL.mute(audio.muted())));
        }

        double seconds() {
            return cuts.length() / 1000.0 / speed;
        }

        /** Nur dieses Stueck des Schnitts, sonst genau wie im ganzen Video; fuer eine Vorschau. */
        State window(long from, long to) {
            Music m = audio.music();
            Audio shifted = m == null ? audio : audio.with(new Music(m.file(), m.decibels(), m.skip() + from / 1000.0 / speed));
            return with(cuts.only(from, to)).with(shifted).with(new Fade(from == 0 ? fade.in() : 0, to >= cuts.length() ? fade.out() : 0));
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
