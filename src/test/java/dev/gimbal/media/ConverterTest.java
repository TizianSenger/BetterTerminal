package dev.gimbal.media;

import dev.gimbal.media.Converter.Kind;
import dev.gimbal.media.Ffmpeg.Info;
import dev.gimbal.media.ImageFiles.Format;
import dev.gimbal.media.VideoPlan.Output;
import javafx.scene.image.Image;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;

/** Jedes Format wirklich schreiben und wieder lesen. Ohne FFmpeg werden diese Tests uebersprungen. */
@EnabledIf("dev.gimbal.media.Films#available")
class ConverterTest {
    @TempDir
    static Path shared;
    private static Path film;
    @TempDir
    Path dir;

    @BeforeAll
    static void source() throws Exception {
        film = Films.film(shared.resolve("film.mp4"));
    }

    private Path copy(String name) throws IOException {
        return Files.copy(film, dir.resolve(name));
    }

    private static Path convert(Path source, Output out, Style style) throws IOException {
        return Converter.media(source, out, style, VideoEdit.Boost.NONE, new Ffmpeg.Job(), p -> assertTrue(p >= 0 && p <= 1));
    }

    private static Path convert(Path source, MediaFormat format) throws IOException {
        return convert(source, new Output(format, 0, 0, false), Style.NONE);
    }

    @Test
    void writesEveryFormatFromEveryOther() throws Exception {
        Path source = copy("film.mp4");
        for (MediaFormat f : MediaFormat.values()) {
            Path made = convert(source, f);
            assertEquals(f == MediaFormat.MP4 ? "film-2.mp4" : "film." + f.extension, made.getFileName().toString(), "nie ueber das Original");
            Info i = Ffmpeg.probe(made);
            assertEquals(4, i.seconds(), 0.2, f.title);
            assertEquals(!f.soundOnly(), i.video(), f.title);
            assertEquals(f != MediaFormat.GIF, i.sound(), f.title);
            assertSame(f, MediaFormat.of(f.extension));
            if (!f.video()) continue;
            // Und zurueck: Was hineinpasst, wird nur umgepackt
            assertEquals("320x240, 4 s, sound", Films.describe(convert(made, MediaFormat.MP4)), f.title);
            assertTrue(f.keepsPicture(i.codec()) && f.keepsSound(i.sounds()), f + " kann sein eigenes Ergebnis umpacken: " + i);
        }
        assertNull(MediaFormat.of("txt"));
        assertSame(MediaFormat.MP4, MediaFormat.of("m4v"));
        assertSame(MediaFormat.AIFF, MediaFormat.of("aif"));
        try (var all = Files.list(dir)) {
            assertTrue(all.noneMatch(p -> p.getFileName().toString().endsWith(".tmp")), "keine Zwischendateien");
        }
    }

    @Test
    void repacksWithoutLoss() throws Exception {
        Path source = copy("film.mp4");
        Info info = Ffmpeg.probe(source);
        Output mov = new Output(MediaFormat.MOV, 0, 0, false);
        assertTrue(VideoPlan.onlyRepacks(info, Style.NONE, mov));
        assertFalse(VideoPlan.onlyRepacks(info, Style.NONE, new Output(MediaFormat.WEBM, 0, 0, false)));
        assertTrue(VideoPlan.onlyRepacks(info, Style.NONE, new Output(MediaFormat.M4A, 0, 0, false)));
        Path made = convert(source, MediaFormat.MOV);
        assertEquals(hash(source), hash(made), "Bild fuer Bild dasselbe");
        // Mehrere Tonspuren bleiben
        Path two = dir.resolve("zwei.mkv");
        Films.run(List.of("-i", source.toString(), "-map", "0:v", "-map", "0:a", "-map", "0:a", "-c", "copy", two.toString()));
        assertEquals(2, Ffmpeg.probe(convert(two, MediaFormat.MP4)).sounds().size());
    }

    private static String hash(Path video) throws IOException {
        Path out = Files.createTempFile("hash", ".txt");
        try {
            Films.run(List.of("-i", video.toString(), "-map", "0:v:0", "-c", "copy", "-bsf:v", "h264_mp4toannexb", "-f", "md5", out.toString()));
            return Files.readString(out);
        } finally {
            Files.delete(out);
        }
    }

    @Test
    void shrinksAndStyles() throws Exception {
        Path source = copy("film.mp4");
        Style noir = Style.NONE.with(Looks.BUILT_IN.stream().filter(l -> "Black & white".equals(l.name())).findFirst().orElseThrow());
        assertEquals("160x120, 4 s, sound", Films.describe(convert(source, new Output(MediaFormat.MP4, 0, 120, false), noir)));
        Path small = convert(source, new Output(MediaFormat.WEBM, 0.1, 0, false), Style.NONE);
        assertTrue(Files.size(small) < 130_000, "etwa 0,1 MB: " + Files.size(small));
        Path better = Converter.media(source, new Output(MediaFormat.MKV, 0, 0, false), Style.NONE, new VideoEdit.Boost(480, 50), new Ffmpeg.Job(), p -> { });
        assertEquals("640x480, 4 s, sound", Films.describe(better));
        assertEquals(50, Ffmpeg.probe(better).fps(), 1);
    }

    @Test
    void joinsDifferentVideos() throws Exception {
        Path first = copy("eins.mp4");
        Path second = dir.resolve("zwei.mkv");
        Films.run(List.of("-f", "lavfi", "-i", "color=green:s=100x200:r=10:d=1", "-c:v", "libopenh264", second.toString()));
        List<Double> seen = new ArrayList<>();
        Path made = Converter.join(List.of(first, second, first), new Output(MediaFormat.MP4, 0, 0, false), new Ffmpeg.Job(), seen::add);
        assertEquals("eins-joined.mp4", made.getFileName().toString());
        assertEquals("320x240, 9 s, sound", Films.describe(made));
        assertFalse(seen.isEmpty());
        Path song = Wavs.write(dir.resolve("lied.wav"), 8000, 16, 1, 1, t -> 0);
        assertThrows(IOException.class, () -> Converter.join(List.of(first, song), Output.STANDARD, new Ffmpeg.Job(), p -> { }));
    }

    /** Mit Uebergang: Bild und Ton blenden ineinander, und der Film wird um jede Blende kuerzer. */
    @Test
    void joinsWithACrossfade() throws Exception {
        Path first = copy("eins.mp4");
        Path made = Converter.join(List.of(first, first, first), new Output(MediaFormat.MP4, 0, 0, false), 1, new Ffmpeg.Job(), p -> { });
        assertEquals("320x240, 10 s, sound", Films.describe(made), "3 mal 4 s, zwei Uebergaenge zu je 1 s");
        String args = String.join(" ", VideoPlan.join(List.of(Ffmpeg.probe(first), Ffmpeg.probe(first)), List.of(first, first),
                Output.STANDARD, dir.resolve("x.mp4"), 9).arguments());
        assertTrue(args.contains("xfade=transition=fade:duration=2"), "hoechstens die Haelfte des kuerzesten: " + args);
        assertTrue(args.contains("acrossfade=d=2"), args);
        assertFalse(String.join(" ", VideoPlan.join(List.of(Ffmpeg.probe(first)), List.of(first), Output.STANDARD, dir.resolve("y.mp4"), 1).arguments()).contains("xfade"),
                "ein einzelnes Video braucht keinen Uebergang");
    }

    @Test
    void saysWhatIsMissing() throws Exception {
        Path song = Wavs.write(dir.resolve("lied.wav"), 8000, 16, 1, 1, t -> 0.1);
        assertThrows(IOException.class, () -> convert(song, MediaFormat.MP4), "kein Bild");
        assertEquals("1 s, sound", Films.describe(convert(song, MediaFormat.WMA)));
        Path silent = dir.resolve("stumm.mp4");
        Films.run(List.of("-i", film.toString(), "-an", "-c:v", "copy", silent.toString()));
        assertThrows(IOException.class, () -> convert(silent, MediaFormat.MP3), "kein Ton");
        assertEquals("320x240, 4 s, silent", Films.describe(convert(silent, MediaFormat.WEBM)));
        Ffmpeg.Job stopped = new Ffmpeg.Job();
        stopped.cancel();
        assertThrows(CancellationException.class, () -> Converter.media(silent, new Output(MediaFormat.MKV, 0, 0, false), Style.NONE, VideoEdit.Boost.NONE, stopped, p -> { }));
        assertFalse(Files.exists(dir.resolve("stumm.mkv")));
    }

    @Test
    void readsAndWritesEveryPicture() throws Exception {
        BufferedImage image = new BufferedImage(64, 32, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 64; x++) for (int y = 0; y < 32; y++) image.setRGB(x, y, x < 32 ? 0xFFC02020 : 0xFF2020C0);
        Path source = dir.resolve("bild.png");
        ImageIO.write(image, "png", source.toFile());
        for (Format f : Format.available()) {
            if (f == Format.PNG_SET) continue;
            Path made = Converter.picture(source, f, 0.92, Style.NONE);
            Image back = Pictures.read(made);
            assertEquals(2, back.getWidth() / back.getHeight(), f == Format.ICO ? 1 : 0.01, f.toString());
            if (f == Format.ICO) continue;
            int left = back.getPixelReader().getArgb(8, 16);
            assertTrue((left >> 16 & 0xFF) > 150 && (left & 0xFF) < 70, f + ": " + Integer.toHexString(left));
            assertEquals(f == Format.GIF ? null : f, ImageFiles.writable(made), f.toString());
        }
        for (String other : new String[]{"tga", "jp2", "ppm"}) {
            Path made = dir.resolve("anderes." + other);
            Films.run(List.of("-i", source.toString(), made.toString()));
            assertEquals(64, Pictures.read(made).getWidth(), other);
        }
        // Falsche Endung: heisst JPEG, ist AVIF
        Path liar = Files.copy(dir.resolve("bild.avif"), dir.resolve("luege.jpg"));
        assertEquals(64, Pictures.read(liar).getWidth());
        Path broken = Files.writeString(dir.resolve("kaputt.png"), "kein Bild");
        assertThrows(IOException.class, () -> Pictures.read(broken));
        // Verlustfrei heisst verlustfrei
        ImageFiles.write(image, dir.resolve("genau.webp"), Format.WEBP, 1);
        assertEquals(0xFFC02020, Pictures.read(dir.resolve("genau.webp")).getPixelReader().getArgb(31, 5));
        Path moving = dir.resolve("bewegt.webp");
        Films.run(List.of("-f", "lavfi", "-i", "testsrc=s=32x32:r=5:d=1", "-c:v", "libwebp_anim", moving.toString()));
        assertNull(ImageFiles.writable(moving), "ein animiertes Bild wird nicht ueberschrieben");
        assertNull(ImageFiles.writable(dir.resolve("gibt-es-nicht.webp")));
    }

    /** Handys speichern Fotos in Kacheln und drehen sie erst beim Anzeigen. Die Datei hat zwei Kacheln, links rot, rechts blau. */
    @Test
    void putsPhonePicturesTogether() throws Exception {
        Path photo = dir.resolve("foto.avif");
        try (var in = ConverterTest.class.getResourceAsStream("/media/kacheln-gedreht.avif")) {
            Files.copy(in, photo);
        }
        Image image = Pictures.read(photo);
        assertEquals("64.0x128.0", image.getWidth() + "x" + image.getHeight());
        assertTrue((image.getPixelReader().getArgb(5, 5) >> 16 & 0xFF) > 200, "oben rot");
        assertTrue((image.getPixelReader().getArgb(5, 120) & 0xFF) > 200, "unten blau");
    }

    @Test
    void offersWhatFits() {
        assertSame(Kind.IMAGE, Kind.of(Path.of("a.heic")));
        assertSame(Kind.VIDEO, Kind.of(Path.of("a.MTS")));
        assertSame(Kind.SOUND, Kind.of(Path.of("a.opus")));
        assertNull(Kind.of(Path.of("a.ts")), "TypeScript ist kein Video");
        assertTrue(Converter.targets(Kind.VIDEO).contains(MediaFormat.MP3));
        assertFalse(Converter.targets(Kind.SOUND).contains(MediaFormat.MP4));
        assertTrue(Converter.targets(Kind.IMAGE).contains(Format.WEBP));
    }
}
