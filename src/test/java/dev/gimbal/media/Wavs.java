package dev.gimbal.media;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.DoubleUnaryOperator;

/** Kleine WAV-Dateien fuer Tests. */
public final class Wavs {
    private Wavs() {}

    /** @param wave Sekunde -> Ausschlag von -1 bis 1, auf allen Kanaelen gleich */
    public static Path write(Path file, float rate, int bits, int channels, double seconds, DoubleUnaryOperator wave) throws IOException {
        int frames = (int) Math.round(seconds * rate);
        int size = bits / 8;
        byte[] data = new byte[frames * channels * size];
        int at = 0;
        for (int i = 0; i < frames; i++) {
            long v = Math.round(wave.applyAsDouble(i / (double) rate) * (Math.pow(2, bits - 1) - 1));
            if (bits == 8) v += 128; // 8 Bit ist in WAV vorzeichenlos
            for (int c = 0; c < channels; c++) for (int b = 0; b < size; b++) data[at++] = (byte) (v >> 8 * b);
        }
        AudioFormat format = new AudioFormat(rate, bits, channels, bits > 8, false);
        AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(data), format, frames), AudioFileFormat.Type.WAVE, file.toFile());
        return file;
    }

    public static double sine(double hertz, double seconds) {
        return Math.sin(2 * Math.PI * hertz * seconds);
    }
}
