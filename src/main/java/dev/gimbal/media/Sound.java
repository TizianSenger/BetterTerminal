package dev.gimbal.media;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioFormat.Encoding;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;
import java.io.IOException;
import java.nio.file.Path;

/** Eine unkomprimierte Aufnahme im Speicher, so wie sie in der Datei steht; Werte werden erst beim Lesen umgerechnet. */
final class Sound {
    /** Mehr passt nicht sicher in den Speicher: etwa 50 Minuten in CD-Qualitaet. */
    static final long MAX_BYTES = 500_000_000;

    private final byte[] data;
    private final int channels;
    private final int bytes;
    private final boolean floats;
    private final float rate;

    private Sound(byte[] data, AudioFormat format) {
        this.data = data;
        channels = format.getChannels();
        bytes = format.getSampleSizeInBits() / 8;
        floats = Encoding.PCM_FLOAT.equals(format.getEncoding());
        rate = format.getSampleRate();
    }

    /** Liest WAV, AIFF und AU. Blockiert. */
    static Sound read(Path file) throws IOException {
        try (AudioInputStream in = AudioSystem.getAudioInputStream(file.toFile())) {
            AudioFormat f = in.getFormat();
            boolean floats = Encoding.PCM_FLOAT.equals(f.getEncoding()) && f.getSampleSizeInBits() == 32 && !f.isBigEndian();
            if (floats) return new Sound(load(in), f);
            int bits = f.getSampleSizeInBits() <= 16 ? 16 : f.getSampleSizeInBits() <= 24 ? 24 : 32;
            AudioFormat wanted = new AudioFormat(Encoding.PCM_SIGNED, f.getSampleRate(), bits, f.getChannels(), f.getChannels() * bits / 8, f.getSampleRate(), false);
            if (f.matches(wanted)) return new Sound(load(in), wanted);
            if (!AudioSystem.isConversionSupported(wanted, f)) throw new IOException("This kind of WAV file is not supported: " + f);
            try (AudioInputStream converted = AudioSystem.getAudioInputStream(wanted, in)) {
                return new Sound(load(converted), wanted);
            }
        } catch (UnsupportedAudioFileException e) {
            throw new IOException("This is not a readable WAV file", e);
        }
    }

    private static byte[] load(AudioInputStream in) throws IOException {
        long size = in.getFrameLength() * in.getFormat().getFrameSize();
        if (size > MAX_BYTES) throw new IOException("This recording is too long to edit, up to about 50 minutes work");
        byte[] all = in.readNBytes((int) MAX_BYTES + 1);
        if (all.length > MAX_BYTES) throw new IOException("This recording is too long to edit, up to about 50 minutes work");
        return all;
    }

    long frames() {
        return data.length / ((long) channels * bytes);
    }

    int channels() {
        return channels;
    }

    float rate() {
        return rate;
    }

    /** Format zum Abspielen und Speichern: gleiche Rate und Kanaele; aus Gleitkomma werden 24 Bit. */
    AudioFormat format() {
        int bits = floats || bytes > 3 ? 24 : bytes * 8;
        return new AudioFormat(rate, bits, channels, true, false);
    }

    /** Ein Wert von -1 bis 1. */
    float sample(long frame, int channel) {
        int i = (int) ((frame * channels + channel) * bytes);
        if (floats) return Float.intBitsToFloat(little(i, 4));
        return switch (bytes) {
            case 2 -> (short) little(i, 2) / 32768f;
            case 3 -> (little(i, 3) << 8 >> 8) / 8388608f;
            default -> little(i, 4) / 2147483648f;
        };
    }

    private int little(int at, int count) {
        int v = 0;
        for (int i = 0; i < count; i++) v |= (data[at + i] & 0xFF) << 8 * i;
        return v;
    }
}
