package dev.gimbal.media;

import dev.gimbal.media.Gpu.Powers;
import dev.gimbal.media.ImageFiles.Format;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Vergroessert Bilder mit glatten, scharfen Kanten, wenn moeglich auf der Grafikkarte. Blockiert. */
final class Enlarger {
    /** Mehr Bildpunkte passen nicht sicher in den Speicher. */
    static final long MAX_PIXELS = 100_000_000;

    private Enlarger() {}

    /** Die Groesse nach dem Vergroessern; bleibt unter dem, was noch geht. */
    static VideoPlan.Size size(int width, int height, double factor) {
        double most = Math.min((double) ResizePanel.MAX / Math.max(width, height), Math.sqrt((double) MAX_PIXELS / ((double) width * height)));
        double f = Math.max(1, Math.min(factor, most));
        return new VideoPlan.Size((int) Math.round(width * f), (int) Math.round(height * f));
    }

    static BufferedImage apply(BufferedImage image, VideoPlan.Size size) {
        if (!Ffmpeg.available()) return Develop.apply(ImageOps.resize(image, size.width(), size.height()), Grade.NONE.with(Grade.Param.SHARPNESS, 0.25));
        try {
            return run(image, size, Gpu.powers());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static BufferedImage run(BufferedImage image, VideoPlan.Size size, Powers powers) throws IOException {
        Path folder = Files.createTempDirectory("gimbal-large-");
        Path in = folder.resolve("in.png");
        Path out = folder.resolve("out.png");
        try {
            Files.write(in, ImageFiles.encode(image, Format.PNG, 1));
            boolean card = powers.enlarge() >= 0;
            List<String> a = new ArrayList<>(card ? Powers.use(powers.enlarge()) : List.of());
            String scale = card ? "format=rgba,hwupload,libplacebo=w=" + size.width() + ":h=" + size.height() + ":upscaler=ewa_lanczossharp,hwdownload,format=rgba"
                    : "scale=" + size.width() + ":" + size.height() + ":flags=lanczos";
            a.addAll(List.of("-i", in.toString(), "-vf", scale + ",format=gbrap,cas=0.5,format=rgba", "-frames:v", "1", "-f", "image2", "-update", "1", "-c:v", "png", out.toString()));
            Ffmpeg.run(a, new Ffmpeg.Job(), s -> { });
            return ImageOps.argb(ImageIO.read(out.toFile()));
        } finally {
            Files.deleteIfExists(in);
            Files.deleteIfExists(out);
            Files.deleteIfExists(folder);
        }
    }
}
