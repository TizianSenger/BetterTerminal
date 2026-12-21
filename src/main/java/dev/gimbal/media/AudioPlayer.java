package dev.gimbal.media;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.util.function.Consumer;

/** Spielt einen {@link Take} ab, auf einem eigenen Thread. Alle Methoden duerfen vom JavaFX-Thread kommen und warten nicht. */
final class AudioPlayer {
    private final Consumer<String> failed;
    private volatile Run run;

    /** @param failed bekommt einen Grund, etwa wenn es keinen Lautsprecher gibt; auf dem Abspiel-Thread */
    AudioPlayer(Consumer<String> failed) {
        this.failed = failed;
    }

    private final class Run implements Runnable {
        private final Take take;
        private final AudioFormat format;
        private final long from;
        private final long to;
        private volatile boolean stopped;
        private volatile long position;

        Run(Take take, AudioFormat format, long from, long to) {
            this.take = take;
            this.format = format;
            this.from = from;
            this.to = to;
            position = from;
        }

        @Override
        public void run() {
            int chunk = Math.max(256, Math.round(format.getSampleRate() / 40));
            try (SourceDataLine line = AudioSystem.getSourceDataLine(format)) {
                line.open(format, chunk * 4 * format.getFrameSize());
                line.start();
                for (long at = from; at < to && !stopped; ) {
                    int n = (int) Math.min(chunk, to - at);
                    byte[] bytes = take.bytes(at, n, format);
                    line.write(bytes, 0, bytes.length);
                    at += n;
                    position = Math.min(to, from + line.getLongFramePosition()); // was man hoert, nicht was schon im Puffer liegt
                }
                if (stopped) line.flush();
                else line.drain();
                if (!stopped) position = to;
            } catch (LineUnavailableException | IllegalArgumentException e) {
                failed.accept("No sound output: " + e.getMessage());
            } finally {
                if (run == this) run = null;
            }
        }
    }

    boolean playing() {
        return run != null;
    }

    /** Die Stelle, die man gerade hoert; -1 = es laeuft nichts. */
    long position() {
        Run r = run;
        return r == null ? -1 : r.position;
    }

    void play(Take take, AudioFormat format, long from, long to) {
        stop();
        Run next = new Run(take, format, from, to);
        run = next;
        Thread.ofPlatform().daemon().name("gimbal-audio").start(next);
    }

    void stop() {
        Run r = run;
        if (r != null) r.stopped = true;
        run = null;
    }
}
