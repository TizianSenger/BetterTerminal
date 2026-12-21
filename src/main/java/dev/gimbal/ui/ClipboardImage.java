package dev.gimbal.ui;

import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.image.Image;
import javafx.scene.input.Clipboard;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Ein Bild aus der Zwischenablage, etwa ein Screenshot, als neue Datei ablegen. */
public final class ClipboardImage {
    private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss");

    private ClipboardImage() {}

    public static boolean available() {
        return Clipboard.getSystemClipboard().hasImage();
    }

    /** Speichert das Bild in diesem Ordner und oeffnet es. */
    public static void paste(AppContext app, Path folder) {
        Image image = available() ? Clipboard.getSystemClipboard().getImage() : null;
        if (image == null || folder == null) {
            app.workspace().toast("There is no image in the clipboard.", Tone.INFO);
            return;
        }
        Async.run(() -> save(image, folder), file -> {
            app.activity.note("Saved the image from the clipboard as " + Texts.name(file));
            app.workspace().openFile(file);
        }, t -> app.workspace().toast("Couldn't save the image: " + Texts.message(t), Tone.ERROR));
    }

    static Path save(Image image, Path folder) throws IOException {
        BufferedImage pixels = SwingFXUtils.fromFXImage(image, null);
        String name = "image-" + LocalDateTime.now().format(NAME);
        Path file = folder.resolve(name + ".png");
        for (int i = 2; Files.exists(file); i++) file = folder.resolve(name + "-" + i + ".png");
        if (!ImageIO.write(pixels, "png", file.toFile())) throw new IOException("Can't write PNG");
        return file;
    }
}
