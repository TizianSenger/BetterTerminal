package dev.gimbal.media;

import dev.gimbal.media.AudioEdit.Fade;
import dev.gimbal.media.AudioEdit.State;
import dev.gimbal.media.CutList.Piece;

import javax.sound.sampled.AudioFormat;

/** Die Aufnahme, wie sie nach der Bearbeitung klingt: geschnitten, geblendet, in der richtigen Lautstaerke. */
final class Take {
    private final Sound sound;
    private final State state;
    private final double volume;
    private final long length;
    /** Das zuletzt gelesene Stueck; fast immer liegt der naechste Wert im selben. */
    private Piece piece;
    private long pieceStart;

    Take(Sound sound, State state) {
        this.sound = sound;
        this.state = state;
        volume = Math.pow(10, state.decibels() / 20);
        length = state.cuts().length();
    }

    long length() {
        return length;
    }

    int channels() {
        return sound.channels();
    }

    float rate() {
        return sound.rate();
    }

    private long source(long position) {
        if (piece == null || position < pieceStart || position >= pieceStart + piece.length()) {
            pieceStart = 0;
            for (Piece p : state.cuts().pieces()) {
                piece = p;
                if (position < pieceStart + p.length()) break;
                pieceStart += p.length();
            }
        }
        return piece.from() + position - pieceStart;
    }

    /** Alle Kanaele an dieser Stelle; kann ueber 1 liegen, wenn die Lautstaerke zu hoch steht. */
    void frame(long position, double[] out) {
        long at = source(position);
        double gain = volume;
        for (Fade f : state.fades()) gain *= f.gain(at);
        for (int c = 0; c < out.length; c++) out[c] = sound.sample(at, c) * gain;
    }

    double peak() {
        return peak(0, length);
    }

    double peak(long from, long to) {
        double[] frame = new double[channels()];
        double max = 0;
        for (long i = from; i < to; i++) {
            frame(i, frame);
            for (double v : frame) max = Math.max(max, Math.abs(v));
        }
        return max;
    }

    /** Werte fuer Lautsprecher oder Datei; zu Lautes wird begrenzt statt umzuschlagen. */
    byte[] bytes(long from, int frames, AudioFormat format) {
        int size = format.getSampleSizeInBits() / 8;
        double scale = Math.pow(2, format.getSampleSizeInBits() - 1);
        double[] frame = new double[channels()];
        byte[] out = new byte[frames * channels() * size];
        int at = 0;
        for (int i = 0; i < frames; i++) {
            frame(from + i, frame);
            for (double v : frame) {
                long value = Math.round(Math.max(-scale, Math.min(scale - 1, v * scale)));
                for (int b = 0; b < size; b++) out[at++] = (byte) (value >> 8 * b);
            }
        }
        return out;
    }
}
