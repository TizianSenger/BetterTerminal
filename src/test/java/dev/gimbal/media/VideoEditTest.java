package dev.gimbal.media;

import dev.gimbal.media.Ffmpeg.Info;
import dev.gimbal.media.ImageOps.Box;
import dev.gimbal.media.Grade.Param;
import dev.gimbal.media.VideoEdit.Audio;
import dev.gimbal.media.VideoEdit.Fade;
import dev.gimbal.media.VideoEdit.Music;
import dev.gimbal.media.VideoEdit.State;
import dev.gimbal.media.VideoPlan.Output;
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

    private static void run(VideoPlan plan) throws IOException {
        MediaFiles.run(plan, new Ffmpeg.Job(), s -> { });
    }

    private BufferedImage frame(Path video, double at) throws IOException {
        Path png = dir.resolve("frame.png");
        Films.run(List.of("-y", "-ss", String.valueOf(at), "-i", video.toString(), "-frames:v", "1", "-update", "1", png.toString()));
        return ImageIO.read(png.toFile());
    }

    private static void assertColor(int expected, int actual, String what) {
        for (int shift = 0; shift < 24; shift += 8) {
            assertEquals(expected >> shift & 0xFF, actual >> shift & 0xFF, 12, what + ": " + Integer.toHexString(expected) + " statt " + Integer.toHexString(actual));
        }
    }

    private Info export(VideoEdit e, Output out) throws IOException {
        Path target = dir.resolve("neu." + out.format().extension);
        run(VideoPlan.export(e.info, e.now(), out, film, target));
        return Ffmpeg.probe(target);
    }

    private static Output output(MediaFormat f) {
        return new Output(f, 0, f == MediaFormat.GIF ? 100 : 0, true);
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
        assertEquals(new Info(3723.5, "hevc", 1080, 1920, 29.97, List.of(), true, "", false), phone);
        Info song = Ffmpeg.parse("  Duration: 00:03:00.00\n Stream #0:0: Audio: mp3\n Stream #0:1: Video: mjpeg, yuvj420p, 500x500, 90k tbr (attached pic)");
        assertFalse(song.video(), "ein Titelbild ist kein Video");
        assertTrue(song.sound());
    }

    @Test
    @EnabledIf("ffmpeg")
    void trimsFastAndExactly() throws Exception {
        VideoEdit e = new VideoEdit(Ffmpeg.probe(film));
        e.set(e.now().with(e.now().cuts().only(1000, 2500)));
        assertTrue(VideoPlan.fast(e.info, e.now(), Output.STANDARD));
        assertEquals(1.5, export(e, Output.STANDARD).seconds(), 0.3);
        assertFalse(VideoPlan.fast(e.info, e.now(), output(MediaFormat.MP4)));
        assertEquals(1.5, export(e, output(MediaFormat.MP4)).seconds(), 0.1);
    }

    @Test
    @EnabledIf("ffmpeg")
    void cutsCropsTurnsAndSpeedsUp() throws Exception {
        VideoEdit e = new VideoEdit(Ffmpeg.probe(film));
        e.set(e.now().with(e.now().cuts().without(1000, 2000)));
        e.set(e.now().cropped(new Box(160, 0, 101, 200)).turned().faster(2).with(e.now().audio().louder(-6)));
        Info i = export(e, output(MediaFormat.MP4));
        assertEquals(1.5, i.seconds(), 0.1, "3 s in doppeltem Tempo");
        assertEquals("200x100", i.width() + "x" + i.height(), "gedreht, gerade Seiten");
        assertTrue(i.sound());
        e.set(e.now().with(e.now().audio().mute(true)));
        assertFalse(export(e, output(MediaFormat.MP4)).sound(), "stumm");
        for (int turn = 0; turn < 3; turn++) {
            e.set(e.now().turned());
            export(e, output(MediaFormat.MP4));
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
        assertEquals(100, export(e, output(MediaFormat.GIF)).width());
        for (MediaFormat p : MediaFormat.forSound()) {
            Info i = export(e, output(p));
            assertFalse(i.video());
            assertEquals(4, i.seconds(), 0.1);
        }
        export(e, new Output(MediaFormat.MP4, 0.1, 0, false));
        assertTrue(Files.size(dir.resolve("neu.mp4")) < 130_000, "passt etwa in 0,1 MB: " + Files.size(dir.resolve("neu.mp4")));
        assertTrue(VideoPlan.bits(e.info, e.now(), new Output(MediaFormat.MP4, 9999, 0, false), true) <= VideoPlan.bits(e.info, e.now(), Output.STANDARD, true));
    }

    @Test
    @EnabledIf("ffmpeg")
    void takesStillsAndPreviews() throws Exception {
        VideoEdit e = new VideoEdit(Ffmpeg.probe(film));
        e.set(e.now().cropped(new Box(200, 20, 50, 60)).turned());
        Path png = dir.resolve("bild.png");
        run(VideoPlan.still(e.info, e.now(), 1500, film, png));
        BufferedImage img = ImageIO.read(png.toFile());
        assertEquals(60, img.getWidth());
        assertTrue((img.getRGB(30, 25) & 0xFF) > 200, "der blaue Teil");
        run(VideoPlan.strip(e.info, 10, 40, film, png));
        assertEquals(40, ImageIO.read(png.toFile()).getHeight());
        Path small = dir.resolve("vorschau.mp4");
        run(VideoPlan.preview(e.info, film, small));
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
    @EnabledIf("ffmpeg")
    void exportLooksLikeThePreview() throws Exception {
        VideoEdit e = new VideoEdit(Ffmpeg.probe(film));
        BufferedImage plain = frame(film, 1);
        for (Style.Look look : Looks.BUILT_IN) {
            Style style = Style.NONE.with(look);
            Grade grade = style.grade().with(Param.GRAIN, 0);
            e.set(e.now().with(Style.NONE.with(grade)));
            export(e, output(MediaFormat.MP4));
            BufferedImage expected = Develop.apply(plain, grade);
            BufferedImage actual = frame(dir.resolve("neu.mp4"), 1);
            for (int[] p : new int[][]{{80, 120}, {240, 120}, {20, 20}}) assertColor(expected.getRGB(p[0], p[1]), actual.getRGB(p[0], p[1]), look.name() + " bei " + p[0]);
        }
        // Alle Regler auf einmal: Es muss nur laufen
        Grade all = Grade.NONE;
        for (Param p : Param.values()) all = all.with(p, 0.5);
        e.set(e.now().with(Style.NONE.with(all)).steady(true));
        assertEquals("320x240, 4 s, sound", Films.describe(exported(e, output(MediaFormat.MP4))));
    }

    private Path exported(VideoEdit e, Output out) throws IOException {
        export(e, out);
        return dir.resolve("neu." + out.format().extension);
    }

    @Test
    @EnabledIf("ffmpeg")
    void showsTitlesAndFades() throws Exception {
        VideoEdit e = new VideoEdit(Ffmpeg.probe(film));
        Title t = new Title("MMMM\nMMMM", 1000, 2000, 0.5, 0.5, 0.3, 0xFFFFFF, Title.Design.BOX, Title.Motion.NONE);
        e.set(e.now().titled(null, t));
        assertEquals(e.now(), e.now().titled(Title.of("fremd", 0, 1), null), "nichts zu tauschen");
        Path out = exported(e, output(MediaFormat.MP4));
        assertTrue(bright(frame(out, 1.5)) > 500, "Text zu sehen");
        assertEquals(0, bright(frame(out, 0.5)));
        assertEquals(0, bright(frame(out, 2.5)));
        // Davor eine halbe Sekunde weg und doppelt so schnell: Der Text wandert mit
        e.set(e.now().with(e.now().cuts().without(0, 500)).faster(2));
        out = exported(e, output(MediaFormat.MP4));
        assertTrue(bright(frame(out, 0.5)) > 500);
        assertEquals(0, bright(frame(out, 0.1)));
        assertTrue(bright(still(e.now(), 1000)) > 500, "auch im Standbild");
        assertTrue(bright(still(e.now().window(700, 1200), 0)) > 500, "und in der Vorschau eines Stuecks");
        e.set(e.now().with(e.now().cuts().without(500, 1500)));
        out = exported(e, output(MediaFormat.MP4));
        assertEquals(0, bright(frame(out, 0.25)), "seine Stelle ist weg, er auch");
        e.set(State.of(CutList.whole(4000)).with(new Fade(1, 1)));
        out = exported(e, output(MediaFormat.MP4));
        assertTrue((frame(out, 0).getRGB(80, 120) >> 16 & 0xFF) < 30 && (frame(out, 3.9).getRGB(80, 120) >> 16 & 0xFF) < 60, "schwarz am Rand");
        assertTrue((frame(out, 2).getRGB(80, 120) >> 16 & 0xFF) > 200);
        assertEquals(new Fade(1, 0), e.now().window(0, 1000).fade());
        assertEquals(new Fade(0, 1), e.now().window(1000, 4000).fade());
        for (Title.Design d : Title.Design.values()) {
            for (double at : new double[]{0, 0.5, 1}) {
                BufferedImage layer = Title.of("Ein ziemlich langer Text, der gar nicht passt", 0, 1).at(at, at).sized(0.3).with(d).layer(320, 240);
                assertTrue(java.util.stream.IntStream.range(0, 240).anyMatch(y -> layer.getRGB(160, y) >>> 24 > 0), d + " ist zu sehen");
                for (int y = 0; y < 240; y++) assertEquals(0, layer.getRGB(1, y) >>> 24 | layer.getRGB(318, y) >>> 24, d + " bleibt im Bild");
            }
        }
    }

    @Test
    void titlesMoveAndCanBeDragged() {
        Title t = Title.of("Hallo", 0, 2000).with(Title.Motion.RISE);
        assertEquals(0, t.pose(0, 2).opacity());
        assertEquals(0.07, t.pose(0, 2).down(), 1e-9);
        assertEquals(new Title.Pose(1, 0, 0), t.pose(1, 2));
        assertTrue(t.pose(1.9, 2).opacity() < 0.5);
        assertTrue(t.with(Title.Motion.SLIDE).pose(0.1, 2).left() < 0);
        assertEquals(new Title.Pose(1, 0, 0), t.with(Title.Motion.NONE).pose(0, 2));
        Title up = t.dragged(0.2, -0.4, 640, 360);
        assertTrue(up.x() > 0.5 && up.y() < 0.7);
        assertEquals(0.5, t.dragged(0.01, 0, 640, 360).x(), "rastet in der Mitte ein");
        assertEquals(1, t.dragged(9, 9, 640, 360).x(), "bleibt im Bild");
        assertTrue(up.bounds(640, 360).getWidth() > 20);
        assertEquals("neu", t.write("neu").colored(1).text());
        assertEquals("Slide in", Title.Motion.SLIDE.toString());
    }

    @Test
    @EnabledIf("ffmpeg")
    void exportsMovingTitles() throws Exception {
        VideoEdit e = new VideoEdit(Ffmpeg.probe(film));
        for (Title.Motion m : Title.Motion.values()) {
            e.set(State.of(CutList.whole(4000)).with(List.of(new Title("MMMM", 1000, 3000, 0.5, 0.5, 0.3, 0xFFFFFF, Title.Design.PLAIN, m))));
            Path out = exported(e, output(MediaFormat.MP4));
            assertTrue(bright(frame(out, 2)) > 500, m + " steht");
            assertEquals(0, bright(frame(out, 0.9)), m + " noch nicht");
            assertEquals(0, bright(frame(out, 3.1)), m + " nicht mehr");
            if (m != Title.Motion.NONE) assertTrue(bright(frame(out, 1.12)) < bright(frame(out, 2)) / 2, m + " kommt erst");
        }
    }

    @Test
    @EnabledIf("ffmpeg")
    void exportsAreasAndGlowLikeThePreview() throws Exception {
        VideoEdit e = new VideoEdit(Ffmpeg.probe(film));
        BufferedImage plain = frame(film, 1);
        List<Area> areas = List.of(new Area(Area.Kind.LINEAR, 0.5, 0.2, 0.5, 0.8, false, Grade.NONE.with(Param.EXPOSURE, -0.4)),
                new Area(Area.Kind.RADIAL, 0.25, 0.5, 0.5, 0.9, false, Grade.NONE.with(Param.SATURATION, -0.8).with(Param.CLARITY, 0.3)),
                new Area(Area.Kind.RADIAL, 0.5, 0.5, 0.7, 0.8, true, Grade.NONE.with(Param.BLUR, 0.2)), Area.IDEAS.get(0).area().with(Grade.NONE));
        Style style = Style.NONE.with(Param.GLOW, 0.6).with(areas);
        e.set(e.now().with(style));
        BufferedImage expected = Develop.apply(plain, style);
        BufferedImage actual = frame(exported(e, output(MediaFormat.MP4)), 1);
        for (int[] p : new int[][]{{80, 20}, {80, 120}, {80, 220}, {240, 120}, {240, 200}}) assertColor(expected.getRGB(p[0], p[1]), actual.getRGB(p[0], p[1]), p[0] + "," + p[1]);
    }

    @Test
    @EnabledIf("ffmpeg")
    void enlargesAndSmoothes() throws Exception {
        VideoEdit e = new VideoEdit(Ffmpeg.probe(film));
        State s = e.now().with(e.now().cuts().without(500, 3500)).with(new VideoEdit.Boost(480, 50));
        assertEquals(new VideoPlan.Size(640, 480), VideoPlan.size(e.info, s, Output.STANDARD));
        assertEquals(new VideoPlan.Size(1280, 960), VideoPlan.size(e.info, s.with(new VideoEdit.Boost(9999, 0)), Output.STANDARD), "hoechstens viermal");
        assertFalse(s.onlyTrimmed());
        // Einmal nur mit dem Prozessor und einmal mit dem, was dieser Rechner kann
        for (Gpu.Powers powers : new Gpu.Powers[]{Gpu.Powers.NONE, Gpu.powers()}) {
            Path out = dir.resolve("gross.mp4");
            run(VideoPlan.export(e.info, s, Output.STANDARD, film, out, powers));
            Info i = Ffmpeg.probe(out);
            assertEquals("640x480", i.width() + "x" + i.height(), powers.toString());
            assertEquals(50, i.fps(), 3, powers.toString()); // am Rand eines Stuecks fehlt ein Bild
            assertEquals(1, i.seconds(), 0.15, powers.toString());
            assertColor(frame(film, 0.2).getRGB(80, 120), frame(out, 0.2).getRGB(160, 240), "gleiche Farben, " + powers);
        }
        String slow = String.join(" ", VideoPlan.export(e.info, State.of(CutList.whole(4000)).faster(0.5).with(new VideoEdit.Boost(0, 60)), Output.STANDARD, film, dir.resolve("x.mp4")).arguments());
        assertTrue(slow.contains("minterpolate=fps=120"), "Zeitlupe braucht doppelt so viele");
        String fast = String.join(" ", VideoPlan.export(e.info, State.of(CutList.whole(4000)).faster(4).with(new VideoEdit.Boost(0, 60)), Output.STANDARD, film, dir.resolve("x.mp4")).arguments());
        assertFalse(fast.contains("minterpolate"), "es sind schon genug");
    }

    @Test
    @EnabledIf("ffmpeg")
    void enlargesPictures() throws Exception {
        BufferedImage small = new BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 40; x++) for (int y = 0; y < 20; y++) small.setRGB(x, y, x < 20 ? 0xFFC02020 : 0x00000000);
        assertEquals(new VideoPlan.Size(160, 80), Enlarger.size(40, 20, 4));
        assertEquals(new VideoPlan.Size(40, 20), Enlarger.size(40, 20, 0.5), "nie kleiner");
        assertTrue(Enlarger.size(12_000, 12_000, 4).width() <= ResizePanel.MAX);
        for (Gpu.Powers powers : new Gpu.Powers[]{Gpu.Powers.NONE, Gpu.powers()}) {
            BufferedImage large = Enlarger.run(small, Enlarger.size(40, 20, 4), powers);
            assertEquals(160, large.getWidth());
            assertColor(0xC02020, large.getRGB(40, 40), powers.toString());
            assertTrue(large.getRGB(140, 40) >>> 24 < 10, "Durchsichtiges bleibt es, " + powers);
        }
    }

    private BufferedImage still(State s, long at) throws IOException {
        Path png = dir.resolve("still.png");
        run(VideoPlan.still(Ffmpeg.probe(film), s, at, film, png));
        return ImageIO.read(png.toFile());
    }

    /** So viele fast weisse Bildpunkte. */
    private static int bright(BufferedImage image) {
        int n = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int p = image.getRGB(x, y);
                if ((p >> 16 & 0xFF) > 180 && (p >> 8 & 0xFF) > 180 && (p & 0xFF) > 180) n++;
            }
        }
        return n;
    }

    private double loudness(Path video, String part) throws IOException {
        Path wav = dir.resolve("mess.wav");
        Films.run(List.of("-i", video.toString(), "-map", "0:a:0", "-af", part, "-c:a", "pcm_s16le", wav.toString()));
        return new AudioEdit(Sound.read(wav)).take().peak();
    }

    @Test
    @EnabledIf("ffmpeg")
    void mixesMusicAndEffects() throws Exception {
        Path song = Wavs.write(dir.resolve("lied.wav"), 44_100, 16, 2, 1.5, t -> 0.5 * Wavs.sine(600, t));
        VideoEdit e = new VideoEdit(Ffmpeg.probe(film));
        Audio audio = e.now().audio().with(new Music(song, 0, 0));
        e.set(e.now().with(audio));
        Path out = exported(e, output(MediaFormat.MP4));
        assertEquals("320x240, 4 s, sound", Films.describe(out));
        assertTrue(loudness(out, "atrim=1.8:2") > 0.4, "die Musik beginnt von vorn");
        assertTrue(loudness(out, "atrim=3.8") < 0.2, "und klingt aus");
        e.set(e.now().with(audio.mute(true).with(SoundEffects.PRESETS.get(1).effects())));
        assertTrue(loudness(exported(e, output(MediaFormat.MP4)), "atrim=1:1.2") > 0.4, "nur noch Musik");
        assertEquals(1, e.now().window(1000, 2000).audio().music().skip(), "ein Stueck spielt die richtige Stelle der Musik");
        e.set(e.now().with(Audio.ORIGINAL.with(SoundEffects.PRESETS.get(1).effects())).faster(0.25).with(new Fade(0.5, 0.5)));
        assertEquals("16 s, sound", Films.describe(exported(e, output(MediaFormat.OPUS))), "Zeitlupe in zwei Schritten");
        e.set(State.of(CutList.whole(4000)).with(Audio.ORIGINAL.mute(true)));
        assertEquals("4 s, sound", Films.describe(exported(e, output(MediaFormat.MP3))), "nur der Ton: Stumm gilt fuers Video");
        Path silent = dir.resolve("stumm.mp4");
        Films.run(List.of("-i", film.toString(), "-an", "-c:v", "copy", silent.toString()));
        run(VideoPlan.export(Ffmpeg.probe(silent), State.of(CutList.whole(4000)).with(Audio.ORIGINAL.with(new Music(song, -6, 0))), output(MediaFormat.MP4), silent, dir.resolve("vertont.mp4")));
        assertEquals("320x240, 4 s, sound", Films.describe(dir.resolve("vertont.mp4")));
    }

    @Test
    @EnabledIf("ffmpeg")
    void makesHdrVideosNormal() throws Exception {
        Path hdr = dir.resolve("hdr.mp4");
        Films.run(List.of("-f", "lavfi", "-i", "testsrc2=s=320x240:d=0.4", "-vf", "format=yuv420p,setparams=color_trc=arib-std-b67:color_primaries=bt2020:colorspace=bt2020nc",
                "-c:v", "libsvtav1", hdr.toString()));
        Info i = Ffmpeg.probe(hdr);
        assertTrue(i.hdr(), "erkannt");
        assertEquals("av1", i.codec());
        Path out = dir.resolve("normal.mp4");
        run(VideoPlan.export(i, State.of(CutList.whole(i.millis())), new Output(MediaFormat.MP4, 0, 120, true), hdr, out));
        Info normal = Ffmpeg.probe(out);
        assertEquals("160x120", normal.width() + "x" + normal.height());
        assertFalse(normal.hdr());
        assertEquals("bt709", normal.colors());
        run(VideoPlan.preview(i, hdr, dir.resolve("vorschau.mp4")));
        run(VideoPlan.convert(i, Style.NONE, Output.STANDARD, hdr, dir.resolve("umgepackt.mp4")));
        assertEquals("av1", Ffmpeg.probe(dir.resolve("umgepackt.mp4")).codec(), "umpacken verliert nichts");
    }

    @Test
    void showsTheCommand() {
        VideoEdit e = new VideoEdit(new Info(4, "h264", 320, 240, 25, List.of("aac"), false, "", false));
        State s = e.now().with(e.now().cuts().only(0, 1000));
        String c = VideoPlan.export(e.info, s, Output.STANDARD, Path.of("mein film.mp4"), Path.of("neu.mp4")).command();
        assertEquals("ffmpeg -ss 0.000 -i \"mein film.mp4\" -t 1.000 -map 0:v:0 -map 0:a:0 -c copy -movflags +faststart -f mp4 neu.mp4", c);
    }
    /** Tempo nur fuer Teile: Zeitlupe in der Mitte, schneller am Ende; Grenzen in der Quelle, auch ueber Schnitte hinweg. */
    @Test
    void pacesForParts() {
        State s = State.of(CutList.whole(10_000)).paced(2000, 4000, 0.5).paced(8000, 10_000, 2);
        assertEquals(List.of(new VideoEdit.Pace(2000, 4000, 0.5), new VideoEdit.Pace(8000, 10_000, 2.0)), s.paces());
        assertEquals(0.5, s.factorAt(3000));
        assertEquals(1, s.factorAt(5000));
        // 2 s normal, 2 s halbe Geschwindigkeit = 4 s, 4 s normal, 2 s doppelt = 1 s
        assertEquals(11, s.seconds(), 1e-9);
        assertEquals(6, s.outSeconds(4000), 1e-9, "nach der Zeitlupe");
        assertEquals(5.5, s.faster(2).seconds(), 1e-9, "das Tempo des ganzen Videos gilt dazu");
        assertEquals(List.of(new VideoEdit.Segment(0, 2000, 1), new VideoEdit.Segment(2000, 4000, 0.5), new VideoEdit.Segment(4000, 8000, 1),
                new VideoEdit.Segment(8000, 10_000, 2)), s.segments());
        // Ein Schnitt mitten durch die Zeitlupe: die Grenzen bleiben in der Quelle
        State cut = s.with(s.cuts().without(3000, 5000));
        assertEquals(List.of(new VideoEdit.Segment(0, 2000, 1), new VideoEdit.Segment(2000, 3000, 0.5), new VideoEdit.Segment(5000, 8000, 1),
                new VideoEdit.Segment(8000, 10_000, 2)), cut.segments());
        // Ueberschreiben, teilen, zurueck auf normal, Nachbarn mit gleichem Tempo verschmelzen
        State mixed = s.paced(3000, 9000, 0.25);
        assertEquals(List.of(new VideoEdit.Pace(2000, 3000, 0.5), new VideoEdit.Pace(3000, 9000, 0.25), new VideoEdit.Pace(9000, 10_000, 2.0)), mixed.paces());
        assertEquals(List.of(new VideoEdit.Pace(2000, 3000, 0.5), new VideoEdit.Pace(9000, 10_000, 2.0)), mixed.paced(3000, 9000, 1).paces());
        assertEquals(List.of(new VideoEdit.Pace(2000, 6000, 0.5)), State.of(CutList.whole(10_000)).paced(2000, 4000, 0.5).paced(4000, 6000, 0.5).paces());
        assertSame(s, s.paced(5000, 5000, 3), "leere Auswahl");
        assertFalse(s.onlyTrimmed(), "mit Tempo geht es nicht ohne neues Kodieren");
        // Der Filter: setpts und atempo je Stueck
        String args = String.join(" ", VideoPlan.export(new Info(10, "h264", 320, 240, 25, List.of("aac"), true, "", false), s, Output.STANDARD,
                Path.of("a.mp4"), Path.of("b.mp4")).arguments());
        assertTrue(args.contains("setpts=(PTS-STARTPTS)/0.5"), args);
        assertTrue(args.contains("asetpts=PTS-STARTPTS,atempo=0.5"), args);
        assertTrue(args.contains("atempo=2"), args);
        assertTrue(VideoPlan.tempo(0.25).startsWith("atempo=0.5,atempo=0.5"), VideoPlan.tempo(0.25));
    }

    /** Wirklich gerechnet: vier Sekunden Film, die mittleren zwei in halber Geschwindigkeit, ergeben sechs. */
    @Test
    @EnabledIf("ffmpeg")
    void exportsSlowMotion() throws Exception {
        VideoEdit e = new VideoEdit(Ffmpeg.probe(film));
        e.set(e.now().paced(1000, 3000, 0.5));
        assertEquals(6, export(e, Output.STANDARD).seconds(), 0.2);
    }
    /** Bild im Bild: ein gruenes Video unten rechts, nur von Sekunde 1 bis 3; davor und danach der Film allein. */
    @Test
    @EnabledIf("ffmpeg")
    void showsAPictureInThePicture() throws Exception {
        Path green = dir.resolve("gruen.mp4");
        Films.run(List.of("-f", "lavfi", "-i", "color=green:s=160x90:r=25:d=5", "-c:v", "libopenh264", green.toString()));
        VideoEdit e = new VideoEdit(Ffmpeg.probe(film));
        VideoEdit.Inset inset = new VideoEdit.Inset(green, 1000, 3000, 3, 0.35);
        e.set(e.now().inset(null, inset));
        assertEquals(List.of(inset), e.now().insets());
        assertTrue(inset.shows(1500) && !inset.shows(3000));
        Path target = dir.resolve("bild-im-bild.mp4");
        run(VideoPlan.export(e.info, e.now(), Output.STANDARD, film, target));
        assertEquals(4, Ffmpeg.probe(target).seconds(), 0.1, "die Laenge bleibt");
        assertColor(0x008000, frame(target, 2).getRGB(290, 220), "unten rechts gruen");
        assertColor(0x0000ff, frame(target, 0.5).getRGB(290, 220), "davor noch blau");
        assertColor(0x0000ff, frame(target, 3.5).getRGB(290, 220), "danach wieder blau");
        assertColor(0xff0000, frame(target, 2).getRGB(40, 40), "der Rest bleibt");
        // Ecke, Groesse, Entfernen
        VideoEdit.Inset moved = inset.at(0).sized(0.5);
        State s = e.now().inset(inset, moved);
        assertEquals(List.of(moved), s.insets());
        assertTrue(s.inset(moved, null).insets().isEmpty());
        assertSame(s, s.inset(inset, null), "nicht mehr da");
        String args = String.join(" ", VideoPlan.export(e.info, s, Output.STANDARD, film, target).arguments());
        assertTrue(args.contains("overlay=x=") && args.contains(":y=") && !args.contains("W-w-"), "oben links: " + args);
    }
}
