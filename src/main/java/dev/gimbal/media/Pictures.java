package dev.gimbal.media;

import dev.gimbal.core.Texts;
import dev.gimbal.files.FileTypes;
import dev.gimbal.raw.RawPhoto;
import dev.gimbal.ui.Images;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.image.Image;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Liest jedes Bild, das Gimbal kennt. Was Java nicht versteht, etwa HEIC vom iPhone oder AVIF, uebersetzt FFmpeg;
 * Rohdaten von Kameras entwickelt Gimbal selbst. Blockiert. */
public final class Pictures {
    /** Handys speichern grosse HEIC-Bilder in Kacheln; diese Zeile nennt die Groesse des ganzen Bildes. */
    private static final Pattern TILES = Pattern.compile("Tile Grid: .*?, (\\d{2,6})x(\\d{2,6})");

    private Pictures() {}

    public static Image read(Path file) throws IOException {
        if (RawPhoto.handles(file)) return SwingFXUtils.toFXImage(RawPhoto.open(file).develop(RawPhoto.Settings.NONE), null);
        if (FileTypes.needsImageConversion(file)) return decode(file);
        try {
            return Images.read(file);
        } catch (IOException e) {
            // Die Endung kann luegen: Manches Bild aus dem Netz heisst .jpg und ist ein AVIF
            if (!Ffmpeg.available()) throw e;
            try {
                return decode(file);
            } catch (IOException again) {
                e.addSuppressed(again);
                throw e;
            }
        }
    }

    /** Klein und schnell zu zeichnen. @param side laengere Seite in Bildpunkten */
    public static Image thumbnail(Path file, int side) throws IOException {
        // Rohdaten zu entwickeln dauert; fuer ein kleines Bild reicht das der Kamera
        BufferedImage image = RawPhoto.handles(file) ? RawPhoto.preview(file) : SwingFXUtils.fromFXImage(read(file), null);
        double f = Math.min(1, (double) side / Math.max(image.getWidth(), image.getHeight()));
        return SwingFXUtils.toFXImage(ImageOps.resize(image, (int) Math.round(image.getWidth() * f), (int) Math.round(image.getHeight() * f)), null);
    }

    private static Image decode(Path file) throws IOException {
        Path png = Files.createTempFile("gimbal-image-", ".png");
        try {
            Ffmpeg.run(List.of("-i", file.toString(), "-frames:v", "1", "-pix_fmt", "rgba", "-f", "image2", "-update", "1", "-c:v", "png", png.toString()),
                    new Ffmpeg.Job(), s -> { });
            Image image = Images.read(png);
            Matcher tiles = TILES.matcher(String.join("\n", Ffmpeg.describe(file)));
            // Lieber gar kein Bild als unbemerkt nur eine Ecke davon
            if (tiles.find() && image.getWidth() * image.getHeight() < 0.9 * Double.parseDouble(tiles.group(1)) * Double.parseDouble(tiles.group(2))) {
                throw new IOException("FFmpeg only found a part of " + Texts.name(file));
            }
            return image;
        } finally {
            Files.deleteIfExists(png);
        }
    }
}
