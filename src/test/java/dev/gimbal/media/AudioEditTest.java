package dev.gimbal.media;

import dev.gimbal.media.AudioEdit.State;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Ton schneiden, blenden, messen und speichern, ohne Oberflaeche. */
class AudioEditTest {
    @TempDir
    Path dir;

    private AudioEdit edit(double seconds, java.util.function.DoubleUnaryOperator wave) throws IOException {
        return new AudioEdit(Sound.read(Wavs.write(dir.resolve("ton.wav"), 8000, 16, 1, seconds, wave)));
    }

    private static double at(AudioEdit e, long position) {
        double[] frame = new double[e.sound.channels()];
        e.take().frame(position, frame);
        return frame[0];
    }

    @Test
    void readsEveryDepth() throws Exception {
        for (int bits : new int[]{8, 16, 24, 32}) {
            Sound s = Sound.read(Wavs.write(dir.resolve(bits + ".wav"), 44_100, bits, 2, 0.1, t -> 0.5));
            assertEquals(4410, s.frames(), bits + " Bit");
            assertEquals(2, s.channels());
            assertEquals(0.5, s.sample(100, 1), 0.01, bits + " Bit");
            assertEquals(bits <= 16 ? 16 : 24, s.format().getSampleSizeInBits());
        }
        Files.writeString(dir.resolve("kaputt.wav"), "kein Ton");
        assertThrows(IOException.class, () -> Sound.read(dir.resolve("kaputt.wav")));
    }

    @Test
    void readsFloats() throws Exception {
        var format = new javax.sound.sampled.AudioFormat(javax.sound.sampled.AudioFormat.Encoding.PCM_FLOAT, 8000, 32, 1, 4, 8000, false);
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(400).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 100; i++) b.putFloat(-0.25f);
        Path file = dir.resolve("float.wav");
        javax.sound.sampled.AudioSystem.write(new javax.sound.sampled.AudioInputStream(new java.io.ByteArrayInputStream(b.array()), format, 100),
                javax.sound.sampled.AudioFileFormat.Type.WAVE, file.toFile());
        Sound s = Sound.read(file);
        assertEquals(-0.25, s.sample(50, 0), 0.0001);
        assertEquals(24, s.format().getSampleSizeInBits());
    }

    @Test
    void cutsFadesAndUndoes() throws Exception {
        AudioEdit e = edit(1, t -> t); // der Ausschlag verraet, welche Stelle man hoert
        assertTrue(e.delete(2000, 4000));
        assertEquals(6000, e.length());
        assertEquals(0.5, at(e, 2000), 0.01);
        assertFalse(e.delete(0, 6000), "ganz leer geht nicht");
        e.fade(0, 1000, true);
        assertEquals(0, at(e, 0), 0.001);
        assertEquals(999 / 8000.0 * 0.999, at(e, 999), 0.002);
        e.fade(5000, 6000, false);
        assertEquals(0.5 * 6999 / 8000.0, at(e, 5500) * 6999 / 7500, 0.01, "in der Mitte halb so laut");
        e.volume(-6.0206);
        assertEquals(0.25, at(e, 2000), 0.01, "6 dB leiser ist halb so viel Ausschlag");
        e.fade(10, 10, true);
        for (int i = 0; i < 4; i++) e.history.undo();
        assertEquals(8000, e.length());
        assertFalse(e.history.modified());
        e.keep(1000, 1500);
        assertEquals(500, e.length());
        assertEquals(1000 / 8000.0, at(e, 0), 0.001);
        e.keep(0, 500);
        e.volume(0);
        e.history.undo();
        assertFalse(e.history.canUndo(), "was nichts aendert, ist kein Schritt");
    }

    @Test
    void splitsIntoParts() throws Exception {
        AudioEdit e = edit(1, t -> t);
        e.split(0);
        e.split(8000);
        assertFalse(e.history.canUndo(), "am Rand gibt es nichts zu teilen");
        e.split(2000);
        e.split(6000);
        assertEquals(List.of(2000L, 6000L), e.splitPositions());
        assertEquals(List.of(2000L, 4000L, 2000L), e.parts().stream().map(p -> p.cuts().length()).toList());
        e.delete(1000, 3000);
        assertEquals(List.of(4000L), e.splitPositions(), "die erste Marke ist mit herausgeschnitten");
        e.split(4000);
        assertEquals(List.of(), e.splitPositions(), "noch einmal nimmt sie weg");
        assertEquals(1, e.parts().size());
    }

    @Test
    void savesWhatOneHears() throws Exception {
        AudioEdit e = new AudioEdit(Sound.read(Wavs.write(dir.resolve("stereo.wav"), 44_100, 24, 2, 1, t -> t)));
        e.delete(10_000, 20_000);
        e.volume(6.0206);
        Path out = dir.resolve("neu.wav");
        AudioEdit.write(e.sound, e.now(), out);
        Sound back = Sound.read(out);
        assertEquals(34_100, back.frames());
        assertEquals(24, back.format().getSampleSizeInBits());
        assertEquals(20_000 / 44_100.0 * 2, back.sample(10_000, 0), 0.001);
        assertEquals(1, back.sample(34_000, 1), 0.001, "zu laut: begrenzt, nicht umgeschlagen");
        AudioEdit.write(e.sound, e.parts().get(0), out);
        try (var files = Files.list(dir)) {
            assertEquals(2, files.count(), "keine Zwischendateien");
        }
    }

    @Test
    void measuresLoudnessLikeTheStandard() throws Exception {
        // Bezugswert aus ITU-R BS.1770: 997 Hz mit vollem Ausschlag auf einem Kanal sind -3,01 LUFS
        for (float rate : new float[]{44_100, 48_000}) {
            Sound s = Sound.read(Wavs.write(dir.resolve("ref.wav"), rate, 24, 1, 3, t -> Wavs.sine(997, t)));
            assertEquals(-3.01, Loudness.of(new Take(s, new AudioEdit(s).now())), 0.05, rate + " Hz");
        }
        Sound brief = Sound.read(Wavs.write(dir.resolve("kurz.wav"), 48_000, 24, 1, 0.2, t -> Wavs.sine(997, t)));
        assertEquals(-3, Loudness.of(new Take(brief, new AudioEdit(brief).now())), 0.3);
    }

    @Test
    void normalizesWithoutClipping() throws Exception {
        AudioEdit quiet = edit(3, t -> 0.02 * Wavs.sine(997, t));
        double db = AudioEdit.normalizing(quiet.sound, quiet.now());
        quiet.volume(db);
        assertEquals(AudioEdit.TARGET_LOUDNESS, Loudness.of(quiet.take()), 0.2);
        assertEquals(db, AudioEdit.normalizing(quiet.sound, quiet.now()), 0.01, "noch einmal aendert nichts");
        // Leise mit einem lauten Knacks: Der Knacks bestimmt, wie weit es hoch geht
        AudioEdit click = edit(3, t -> t > 1 && t < 1.001 ? 0.8 : 0.01 * Wavs.sine(997, t));
        click.volume(AudioEdit.normalizing(click.sound, click.now()));
        assertEquals(Math.pow(10, AudioEdit.CEILING / 20), click.take().peak(), 0.01);
        AudioEdit silent = edit(1, t -> 0);
        assertTrue(Double.isNaN(AudioEdit.normalizing(silent.sound, silent.now())));
    }

    @Test
    void shortensLongPausesOnly() throws Exception {
        // 1 s Ton, 3 s Pause, 1 s Ton, 0,3 s Pause, 1 s Ton, 2 s Stille am Ende
        AudioEdit e = edit(8.3, t -> t < 1 || t >= 4 && t < 5 || t >= 5.3 && t < 6.3 ? 0.5 * Wavs.sine(440, t) : 0);
        CutList cuts = AudioEdit.shortenPauses(e.sound, e.now(), 0.5);
        assertEquals(1 + 0.5 + 1 + 0.3 + 1 + 0.5, cuts.length() / 8000.0, 0.05);
        assertEquals(2, cuts.pieces().size() - 1, "zwei Schnitte");
        State shorter = e.now().with(cuts);
        assertEquals(cuts, AudioEdit.shortenPauses(e.sound, shorter, 0.5), "danach ist nichts mehr zu kuerzen");
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIf("dev.gimbal.media.Films#available")
    void changesSoundAndSpeed() throws Exception {
        Path file = Wavs.write(dir.resolve("klang.wav"), 44_100, 16, 2, 2, t -> 0.2 * Wavs.sine(200, t) + 0.2 * Wavs.sine(8000, t));
        AudioEdit e = new AudioEdit(Sound.read(file));
        e.delete(44_100, 66_150);
        e.fade(0, 4410, true);
        e.split(22_050);
        assertTrue(e.fits(e.now()));
        // Jeder Klang laesst die Laenge, wie sie ist
        for (SoundEffects.Preset p : SoundEffects.PRESETS) {
            State s = e.now().with(p.effects());
            Sound made = MediaFiles.effects(file, e.sound, s, e.frames(1), dir.resolve("temp"));
            assertEquals(88_200, made.frames(), p.toString());
            assertEquals(2, made.channels());
            assertEquals(p.effects().none(), e.fits(s), p.name());
        }
        State deep = e.now().with(SoundEffects.NONE.with(SoundEffects.Knob.TREBLE, -1).with(SoundEffects.Knob.PHONE, 0.0));
        e.hear(MediaFiles.effects(file, e.sound, deep, e.frames(1), dir), deep);
        e.history.push(deep);
        assertTrue(e.fits(e.now()));
        assertTrue(e.take().peak() < 0.33, "ohne Hoehen kleiner als " + new Take(e.sound, e.now()).peak());
        State fast = e.now().faster(2, e.frames(2));
        e.hear(MediaFiles.effects(file, e.sound, fast, e.frames(2), dir), fast);
        e.history.push(fast);
        assertEquals((88_200 - 22_050) / 2, e.length(), 2);
        assertEquals(List.of(11_025L), e.splitPositions());
        assertEquals(2205, e.now().fades().get(0).to());
        assertFalse(e.fits(e.history.before()), "zurueck geht es nur mit der alten Fassung");
        assertSame(e.now(), e.history.after());
        // Auch bei wenig Abtastwerten, etwa von einem Diktiergeraet
        Path small = Wavs.write(dir.resolve("klein.wav"), 8000, 24, 1, 1, t -> 0.2 * Wavs.sine(300, t));
        Sound dry = Sound.read(small);
        SoundEffects everything = SoundEffects.NONE;
        for (SoundEffects.Knob k : SoundEffects.Knob.values()) everything = everything.with(k, 1);
        Sound wet = MediaFiles.effects(small, dry, new AudioEdit(dry).now().with(everything), 8000, dir);
        assertEquals(8000, wet.frames());
        assertEquals(24, wet.format().getSampleSizeInBits());
    }

    @Test
    void drawsPeaks() throws Exception {
        AudioEdit e = edit(1, t -> t < 0.5 ? 0 : 0.8);
        float[] p = WaveView.peaks(e.take(), 0, 8000, 100);
        assertEquals(0, p[10]);
        assertEquals(0.8, p[90], 0.01);
        assertEquals(100, WaveView.peaks(e.take(), 7990, 10, 100).length, "staerker gezoomt als Werte da sind");
        assertEquals("1:01.5", AudioEditor.clock(61.49));
    }
}
