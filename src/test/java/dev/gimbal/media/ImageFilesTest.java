package dev.gimbal.media;

import dev.gimbal.media.ImageFiles.Format;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Bilder schreiben und dabei nichts verlieren. */
class ImageFilesTest {
    @TempDir
    Path dir;

    private static BufferedImage picture() {
        BufferedImage img = new BufferedImage(60, 30, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 30; x++) for (int y = 0; y < 30; y++) img.setRGB(x, y, 0xFF000000 | x * 8 << 16 | y * 8);
        return img;
    }

    @Test
    void writesEveryFormat() throws Exception {
        for (Format f : new Format[]{Format.PNG, Format.JPEG, Format.BMP}) {
            BufferedImage back = ImageIO.read(new ByteArrayInputStream(ImageFiles.encode(picture(), f, 0.9)));
            assertEquals(60, back.getWidth(), f.toString());
            int empty = back.getRGB(50, 10);
            if (f == Format.PNG) assertEquals(0, empty >>> 24, "PNG bleibt durchsichtig");
            else assertTrue((empty & 0xFF) > 0xF0, f + ": durchsichtig wird weiss, nicht schwarz");
        }
        assertTrue(ImageFiles.encode(picture(), Format.JPEG, 0.1).length < ImageFiles.encode(picture(), Format.JPEG, 1).length);
    }

    @Test
    void iconsContainAllSizes() throws Exception {
        ByteBuffer b = ByteBuffer.wrap(ImageFiles.encode(picture(), Format.ICO, 1)).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(1, b.getShort(2));
        assertEquals(ImageFiles.ICO_SIZES.length, b.getShort(4));
        for (int i = 0; i < ImageFiles.ICO_SIZES.length; i++) {
            int entry = 6 + 16 * i;
            byte[] png = new byte[b.getInt(entry + 8)];
            b.get(b.getInt(entry + 12), png);
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
            assertEquals(ImageFiles.ICO_SIZES[i], img.getWidth());
            assertEquals(ImageFiles.ICO_SIZES[i], img.getHeight());
            assertEquals(ImageFiles.ICO_SIZES[i] % 256, b.get(entry) & 0xFF);
            assertEquals(0, img.getRGB(2, 0) >>> 24, "breites Bild: oben bleibt es leer statt verzerrt");
        }
    }

    @Test
    void writesASetOfPngs() throws Exception {
        Path target = dir.resolve("logo.png");
        ImageFiles.write(picture(), target, Format.PNG_SET, 1);
        assertEquals(512, ImageIO.read(dir.resolve("logo-512.png").toFile()).getWidth());
        assertEquals(ImageFiles.PNG_SIZES.length, ImageFiles.existing(target, Format.PNG_SET).size());
        assertFalse(Files.exists(target));
    }

    @Test
    void replacesTheFileAndLeavesNothingBehind() throws Exception {
        Path file = Files.writeString(dir.resolve("bild.png"), "alt");
        ImageFiles.write(picture(), file, Format.PNG, 1);
        assertEquals(60, ImageIO.read(file.toFile()).getWidth());
        try (Stream<Path> left = Files.list(dir)) {
            assertEquals(1, left.count(), "keine Zwischendateien");
        }
        Path nowhere = dir.resolve("fehlt").resolve("bild.png");
        assertThrows(IOException.class, () -> ImageFiles.write(picture(), nowhere, Format.PNG, 1));
    }

    @Test
    void namesCopiesAndKnowsReadOnlyFormats() throws Exception {
        assertEquals("foto-edited.jpg", ImageFiles.copyName(dir.resolve("foto.png"), "jpg").getFileName().toString());
        Files.createFile(dir.resolve("foto-edited.jpg"));
        assertEquals("foto-edited-2.jpg", ImageFiles.copyName(dir.resolve("foto.png"), "jpg").getFileName().toString());
        assertEquals(".env-edited.png", ImageFiles.copyName(dir.resolve(".env"), "png").getFileName().toString());
        assertEquals(Format.JPEG, ImageFiles.writable(Path.of("a.JPEG")));
        assertEquals(Format.BMP, ImageFiles.writable(Path.of("a.bmp")));
        for (String name : new String[]{"a.webp", "a.svg", "a.gif"}) assertNull(ImageFiles.writable(Path.of(name)), name);
    }

    @Test
    void showsSizesInWords() {
        assertEquals("999 bytes", MediaUi.size(999));
        assertEquals("12 KB", MediaUi.size(12_345));
        assertEquals("3.4 MB", MediaUi.size(3_400_000));
        assertEquals(0, ResizePanel.parse("12a"));
        assertEquals(640, ResizePanel.parse(" 640 "));
    }
}
