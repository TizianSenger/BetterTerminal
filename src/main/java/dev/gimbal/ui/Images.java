package dev.gimbal.ui;

import java.util.Locale;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.image.Image;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** Liest Bilddateien, auch WebP, das JavaFX selbst nicht kennt. Blockiert, also im Hintergrund aufrufen. */
public final class Images {
    private Images() {}

    public static Image read(Path f) throws IOException {
        if (f.toString().toLowerCase(Locale.ROOT).endsWith(".webp")) {
            BufferedImage b = ImageIO.read(f.toFile());
            if (b == null) throw new IOException("Unknown image format");
            return SwingFXUtils.toFXImage(b, null);
        }
        try (InputStream in = Files.newInputStream(f)) {
            Image i = new Image(in);
            if (i.isError()) throw new IOException(i.getException());
            return i;
        }
    }
}
