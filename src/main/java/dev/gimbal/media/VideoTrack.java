package dev.gimbal.media;

import dev.gimbal.core.Async;
import javafx.geometry.Rectangle2D;
import javafx.scene.image.Image;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Zeitleiste eines Videos: Vorschaubilder und Tonspur. Beides kommt nach und nach aus dem Hintergrund. */
final class VideoTrack implements WaveView.Model {
    private static final Logger LOG = Logger.getLogger(VideoTrack.class.getName());
    private static final int PICTURES = 40;
    private static final int PICTURE_HEIGHT = 48;
    /** Fuer eine Wellenform genuegt wenig: 8000 Werte je Sekunde auf einem Kanal. */
    private static final String RATE = "8000";

    /** Was mit den Texten in der Zeitleiste geschieht. */
    interface Titles {
        void move(int title, long from, long to, boolean amend);

        void pick(int title);

        /** @return -1 = keiner */
        int selected();
    }

    private final VideoEdit edit;
    private Titles titles;
    private final Path folder;
    private final Ffmpeg.Job job = new Ffmpeg.Job();
    private Image pictures;
    private AudioEdit sound;

    VideoTrack(VideoEdit edit, Path folder) {
        this.edit = edit;
        this.folder = folder;
    }

    private record Loaded(Image pictures, Sound sound) {}

    void load(Path file, Runnable ready) {
        Async.run(() -> new Loaded(loadPictures(file), null), l -> {
            pictures = l.pictures();
            ready.run();
        }, VideoTrack::skipped);
        if (!edit.info.sound()) return;
        Async.run(() -> new Loaded(null, loadSound(file)), l -> {
            sound = new AudioEdit(l.sound());
            ready.run();
        }, VideoTrack::skipped);
    }

    /** Ohne Bilder oder Ton in der Zeitleiste laesst sich trotzdem schneiden. */
    private static void skipped(Throwable t) {
        LOG.log(Level.FINE, "Zeitleiste unvollstaendig", t);
    }

    void cancel() {
        job.cancel();
    }

    private Image loadPictures(Path file) throws IOException {
        Path png = MediaFiles.temp(folder, ".png");
        try {
            Ffmpeg.run(VideoPlan.strip(edit.info, PICTURES, PICTURE_HEIGHT, file, png).arguments(), new Ffmpeg.Job(), s -> { });
            try (var in = Files.newInputStream(png)) {
                return new Image(in);
            }
        } finally {
            Files.deleteIfExists(png);
        }
    }

    private Sound loadSound(Path file) throws IOException {
        Path wav = MediaFiles.temp(folder, ".wav");
        try {
            Ffmpeg.run(List.of("-i", file.toString(), "-map", "0:a:0", "-ac", "1", "-ar", RATE, "-c:a", "pcm_s16le", "-f", "wav", wav.toString()), job, s -> { });
            return Sound.read(wav);
        } finally {
            Files.deleteIfExists(wav);
        }
    }

    @Override
    public long length() {
        return edit.length();
    }

    @Override
    public List<Long> joints() {
        return edit.now().cuts().joints();
    }

    void setTitles(Titles next) {
        titles = next;
    }

    @Override
    public double second() {
        return 1000;
    }

    @Override
    public List<WaveView.Bar> bars() {
        VideoEdit.State s = edit.now();
        List<WaveView.Bar> out = new ArrayList<>();
        for (int i = 0; i < s.titles().size(); i++) {
            Title t = s.titles().get(i);
            out.add(new WaveView.Bar(t.text().replace('\n', ' '), s.cuts().position(t.from()), s.cuts().position(t.to()), titles != null && titles.selected() == i));
        }
        return out;
    }

    @Override
    public void move(int bar, long from, long to, boolean amend) {
        CutList cuts = edit.now().cuts();
        titles.move(bar, cuts.source(from), cuts.source(to), amend);
    }

    @Override
    public void pick(int bar) {
        titles.pick(bar);
    }

    /** Der Ton fuer die Wellenform; null, solange er noch nicht gelesen ist. */
    AudioEdit sound() {
        return sound;
    }

    @Override
    public WaveView.Peaks peaks() {
        if (sound == null) return (from, length, width) -> new float[width];
        CutList cuts = edit.now().cuts();
        double perMilli = sound.sound.rate() / 1000.0;
        Take take = sound.take();
        boolean muted = edit.now().audio().muted();
        double gain = muted ? 0 : Math.pow(10, edit.now().audio().decibels() / 20);
        return (from, length, width) -> {
            float[] out = new float[width];
            for (int x = 0; x < width; x++) {
                long a = Math.round(cuts.source(from + length * x / width) * perMilli);
                long n = Math.max(1, Math.round(length * perMilli / width));
                out[x] = (float) (WaveView.peaks(take, Math.min(a, take.length()), Math.max(0, Math.min(n, take.length() - a)), 1)[0] * gain);
            }
            return out;
        };
    }

    @Override
    public Image pictures() {
        return pictures;
    }

    @Override
    public Rectangle2D picture(long position) {
        double one = pictures.getWidth() / PICTURES;
        double part = edit.now().cuts().source(position) / Math.max(1, edit.info.seconds() * 1000);
        int i = (int) Math.max(0, Math.min(PICTURES - 1, Math.floor(part * PICTURES)));
        return new Rectangle2D(i * one, 0, one, pictures.getHeight());
    }
}
