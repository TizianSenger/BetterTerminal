package dev.gimbal.media;

import dev.gimbal.media.Ffmpeg.Info;
import dev.gimbal.media.ImageOps.Box;
import dev.gimbal.media.VideoEdit.Output;
import dev.gimbal.media.VideoEdit.Preset;
import dev.gimbal.media.VideoEdit.State;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Videos wirklich mit FFmpeg bearbeiten und das Ergebnis nachmessen. Ohne FFmpeg werden diese Tests uebersprungen. */
class VideoEditTest {
    @TempDir
    Path dir;
    private Path film;

    static boolean ffmpeg() {
        return Ffmpeg.available();
    }

    @BeforeEach
    void source() throws Exception {
        if (ffmpeg()) film = Films.film(dir.resolve("film mit leer.mp4"));
    }

    private Info export(VideoEdit e, Output out) throws IOException {
        Path target = dir.resolve("neu." + out.preset().extension);
        Films.run(VideoEdit.export(e.info, e.now(), out, film, target));
        return Ffmpeg.probe(target);
    }

    private static Output output(Preset p) {
        return new Output(p, 10, 100, true);
    }

    @Test
    @EnabledIf("ffmpeg")
    void readsWhatIsInAFile() throws Exception {
        Info i = Ffmpeg.probe(film);
        assertEquals(4, i.seconds(), 0.1);
        assertEquals("h264", i.codec());
        assertEquals(320, i.width());
        assertEquals(25, i.fps());
        assertTrue(i.sound() && !i.rotated());
        Path text = Files.writeString(dir.resolve("text.mp4"), "kein Video");
        assertThrows(IOException.class, () -> Ffmpeg.probe(text));
        assertThrows(IOException.class, () -> Films.run(List.of("-i", text.toString(), dir.resolve("x.mp4").toString())));
    }

    @Test
    void understandsPhonesAndCovers() {
        Info phone = Ffmpeg.parse("  Duration: 01:02:03.50, start\n  Stream #0:0[0x1](und): Video: hevc (Main) (hvc1 / 0x31637668), yuv420p(tv), 1920x1080, 29.97 fps, 30 tbr\n"
                + "      Side data:\n        displaymatrix: rotation of -90.00 degrees\n");
        assertEquals(new Info(3723.5, "hevc", 1080, 1920, 29.97, false, true), phone);
        Info song = Ffmpeg.parse("  Duration: 00:03:00.00\n Stream #0:0: Audio: mp3\n Stream #0:1: Video: mjpeg, yuvj420p, 500x500, 90k tbr (attached pic)");
        assertFalse(song.video(), "ein Titelbild ist kein Video");
        assertTrue(song.sound());
    }

    @Test
    @EnabledIf("ffmpeg")
    void trimsFastAndExactly() throws Exception {
        VideoEdit e = new VideoEdit(Ffmpeg.probe(film));
        e.set(e.now().with(e.now().cuts().only(1000, 2500)));
        assertTrue(VideoEdit.fast(e.now(), Output.STANDARD));
        assertEquals(1.5, export(e, Output.STANDARD).seconds(), 0.3);
        assertFalse(VideoEdit.fast(e.now(), output(Preset.ORIGINAL)));
        assertEquals(1.5, export(e, output(Preset.ORIGINAL)).seconds(), 0.1);
    }

    @Test
    @EnabledIf("ffmpeg")
    void cutsCropsTurnsAndSpeedsUp() throws Exception {
        VideoEdit e = new VideoEdit(Ffmpeg.probe(film));
        e.set(e.now().with(e.now().cuts().without(1000, 2000)));
        e.set(e.now().cropped(new Box(160, 0, 101, 200)).turned().faster(2).sound(false, -6));
        Info i = export(e, output(Preset.ORIGINAL));
        assertEquals(1.5, i.seconds(), 0.1, "3 s in doppeltem Tempo");
        assertEquals("200x100", i.width() + "x" + i.height(), "gedreht, gerade Seiten");
        assertTrue(i.sound());
        e.set(e.now().sound(true, 0));
        assertFalse(export(e, output(Preset.ORIGINAL)).sound(), "stumm");
        for (int turn = 0; turn < 3; turn++) {
            e.set(e.now().turned());
            export(e, output(Preset.ORIGINAL));
        }
        assertEquals(0, e.now().turns());
        int steps = 0;
        for (; e.history.canUndo(); steps++) e.history.undo();
        e.set(e.now().with(new CutList(List.of())));
        e.set(e.now());
        assertFalse(e.history.canUndo(), "leer oder gleich ist kein Schritt");
        assertEquals(6, steps);
    }

    @Test
    @EnabledIf("ffmpeg")
    void exportsOtherKinds() throws Exception {
        VideoEdit e = new VideoEdit(Ffmpeg.probe(film));
        assertEquals(100, export(e, output(Preset.GIF)).width());
        for (Preset p : new Preset[]{Preset.MP3, Preset.WAV}) {
            Info i = export(e, output(p));
            assertFalse(i.video());
            assertEquals(4, i.seconds(), 0.1);
        }
        export(e, new Output(Preset.SMALL, 0.1, 0, false));
        assertTrue(Files.size(dir.resolve("neu.mp4")) < 130_000, "passt etwa in 0,1 MB: " + Files.size(dir.resolve("neu.mp4")));
        assertTrue(VideoEdit.bits(e.info, e.now(), new Output(Preset.SMALL, 9999, 0, false), true) <= VideoEdit.bits(e.info, e.now(), Output.STANDARD, true));
    }

    @Test
    @EnabledIf("ffmpeg")
    void takesStillsAndPreviews() throws Exception {
        VideoEdit e = new VideoEdit(Ffmpeg.probe(film));
        e.set(e.now().cropped(new Box(200, 20, 50, 60)).turned());
        Path png = dir.resolve("bild.png");
        Films.run(VideoEdit.still(e.now(), 1500, film, png));
        BufferedImage img = ImageIO.read(png.toFile());
        assertEquals(60, img.getWidth());
        assertTrue((img.getRGB(30, 25) & 0xFF) > 200, "der blaue Teil");
        Films.run(VideoEdit.strip(e.info, 10, 40, film, png));
        assertEquals(40, ImageIO.read(png.toFile()).getHeight());
        Path small = dir.resolve("vorschau.mp4");
        Films.run(VideoEdit.preview(e.info, film, small));
        assertEquals("h264", Ffmpeg.probe(small).codec());
    }

    @Test
    @EnabledIf("ffmpeg")
    void canBeCancelled() {
        Ffmpeg.Job job = new Ffmpeg.Job();
        AtomicReference<Double> seen = new AtomicReference<>(0.0);
        assertThrows(CancellationException.class, () -> Ffmpeg.run(List.of("-re", "-f", "lavfi", "-i", "testsrc=d=60", "-f", "null", "-"), job, s -> {
            seen.set(s);
            job.cancel();
        }));
        assertTrue(seen.get() < 30);
        assertThrows(CancellationException.class, () -> Ffmpeg.run(List.of("-version"), job, s -> { }), "auch schon vor dem Start");
    }

    @Test
    void showsTheCommand() {
        VideoEdit e = new VideoEdit(new Info(4, "h264", 320, 240, 25, true, false));
        State s = e.now().with(e.now().cuts().only(0, 1000));
        String c = VideoEdit.command(VideoEdit.export(e.info, s, Output.STANDARD, Path.of("mein film.mp4"), Path.of("neu.mp4")));
        assertEquals("ffmpeg -ss 0.000 -i \"mein film.mp4\" -t 1.000 -map 0:v:0 -map 0:a:0 -c copy -movflags +faststart -f mp4 neu.mp4", c);
    }
}
