package dev.gimbal.media;

import dev.gimbal.core.Texts;
import dev.gimbal.core.Trash;
import dev.gimbal.files.FileTypes;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Bilder schreiben: PNG, JPEG, BMP und Symbole. Alles hier blockiert. */
public final class ImageFiles {
    /** So gut wird ein JPEG ueberschrieben, wenn niemand etwas anderes sagt: kaum sichtbare Verluste. */
    public static final double QUALITY = 0.92;
    /** Groessen in einer .ico-Datei; mehr als 256 kennt das Format nicht. */
    static final int[] ICO_SIZES = {16, 24, 32, 48, 64, 128, 256};
    static final int[] PNG_SIZES = {16, 32, 48, 64, 128, 256, 512};

    public enum Format {
        PNG("PNG", "png"), JPEG("JPEG", "jpg"), BMP("BMP", "bmp"), ICO("Icon (.ico)", "ico"), PNG_SET("PNGs, 16 to 512 px", "png");

        private final String title;
        private final String extension;

        Format(String title, String extension) {
            this.title = title;
            this.extension = extension;
        }

        public String extension() {
            return extension;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    private ImageFiles() {}

    /** Format zum Ueberschreiben; null, wenn sich die Datei nur lesen laesst. GIF kann animiert sein, das ginge verloren. */
    public static Format writable(Path file) {
        return switch (FileTypes.extension(file)) {
            case "png" -> Format.PNG;
            case "jpg", "jpeg" -> Format.JPEG;
            case "bmp" -> Format.BMP;
            default -> null;
        };
    }

    /** @param quality 0 bis 1, nur fuer JPEG */
    public static byte[] encode(BufferedImage image, Format format, double quality) throws IOException {
        return switch (format) {
            case PNG, PNG_SET -> plain(image, "png");
            case BMP -> plain(opaque(image), "bmp");
            case JPEG -> jpeg(opaque(image), quality);
            case ICO -> ico(image);
        };
    }

    private static byte[] plain(BufferedImage image, String format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, format, out)) throw new IOException("Can't write " + format);
        return out.toByteArray();
    }

    private static byte[] jpeg(BufferedImage image, double quality) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
            ImageWriteParam how = writer.getDefaultWriteParam();
            how.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            how.setCompressionQuality((float) Math.max(0.05, Math.min(1, quality)));
            writer.setOutput(stream);
            writer.write(null, new IIOImage(image, null, null), how);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    /** JPEG und BMP kennen keine Durchsichtigkeit; Weiss ist unauffaelliger als das Schwarz, das sonst herauskaeme. */
    private static BufferedImage opaque(BufferedImage image) {
        BufferedImage out = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, out.getWidth(), out.getHeight());
        g.drawImage(image, 0, 0, null);
        g.dispose();
        return out;
    }

    // ---------------------------------------------------------------- Symbole

    /** Eingepasst in ein Quadrat mit durchsichtigem Rand, damit nichts verzerrt. */
    static BufferedImage square(BufferedImage image, int size) {
        double f = (double) size / Math.max(image.getWidth(), image.getHeight());
        int w = Math.max(1, (int) Math.round(image.getWidth() * f));
        int h = Math.max(1, (int) Math.round(image.getHeight() * f));
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(ImageOps.resize(image, w, h), (size - w) / 2, (size - h) / 2, null);
        g.dispose();
        return out;
    }

    /** Eine .ico-Datei mit allen Groessen, jede als PNG darin; das versteht Windows seit Vista. */
    private static byte[] ico(BufferedImage image) throws IOException {
        List<byte[]> pictures = new ArrayList<>();
        for (int size : ICO_SIZES) pictures.add(plain(square(image, size), "png"));
        int offset = 6 + 16 * pictures.size();
        ByteBuffer b = ByteBuffer.allocate(offset + pictures.stream().mapToInt(p -> p.length).sum()).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) 0).putShort((short) 1).putShort((short) pictures.size());
        for (int i = 0; i < pictures.size(); i++) {
            byte side = (byte) ICO_SIZES[i]; // 256 wird 0, genau so verlangt es das Format
            b.put(side).put(side).put((byte) 0).put((byte) 0).putShort((short) 1).putShort((short) 32);
            b.putInt(pictures.get(i).length).putInt(offset);
            offset += pictures.get(i).length;
        }
        pictures.forEach(b::put);
        return b.array();
    }

    /** Dateien fuer {@link Format#PNG_SET}: aus "logo.png" werden logo-16.png bis logo-512.png. */
    static Map<Path, Integer> pngSet(Path target) {
        Map<Path, Integer> out = new LinkedHashMap<>();
        for (int size : PNG_SIZES) out.put(target.resolveSibling(baseName(target) + "-" + size + ".png"), size);
        return out;
    }

    /** Dateien, die dieses Speichern ueberschreiben wuerde. */
    public static List<Path> existing(Path target, Format format) {
        return (format == Format.PNG_SET ? pngSet(target).keySet() : List.of(target)).stream().filter(Files::exists).toList();
    }

    // ---------------------------------------------------------------- Auf die Platte

    /** Schreibt das Bild; was dort lag, landet im Papierkorb. */
    public static void write(BufferedImage image, Path target, Format format, double quality) throws IOException {
        if (format == Format.PNG_SET) {
            for (Map.Entry<Path, Integer> e : pngSet(target).entrySet()) replace(e.getKey(), plain(square(image, e.getValue()), "png"));
            return;
        }
        replace(target, encode(image, format, quality));
    }

    private static void replace(Path target, byte[] bytes) throws IOException {
        Path temp = Files.createTempFile(folder(target), ".gimbal-", ".tmp");
        try {
            Files.write(temp, bytes);
            replace(target, temp);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /**
     * Setzt eine fertig geschriebene Datei an die Stelle einer anderen; die alte kommt in den Papierkorb. So steht dort
     * nie eine halbe Datei, und gibt es keinen Papierkorb, wird ersetzt.
     */
    public static void replace(Path target, Path finished) throws IOException {
        if (Files.exists(target) && Trash.available()) {
            Path kept = target.resolveSibling(Texts.name(finished) + ".bak");
            Files.copy(target, kept, StandardCopyOption.COPY_ATTRIBUTES);
            try {
                Trash.move(target);
                Files.move(finished, target);
            } catch (IOException e) {
                // Das Original darf nicht verschwinden, wenn danach etwas schiefgeht
                if (!Files.exists(target)) Files.move(kept, target);
                throw e;
            } finally {
                Files.deleteIfExists(kept);
            }
            return;
        }
        Files.move(finished, target, StandardCopyOption.REPLACE_EXISTING);
    }

    /** Der Ordner, in dem die Datei liegt. */
    static Path folder(Path file) {
        Path absolute = file.toAbsolutePath();
        return Objects.requireNonNullElse(absolute.getParent(), absolute);
    }

    static String baseName(Path file) {
        String name = Texts.name(file);
        int dot = name.lastIndexOf('.');
        return dot <= 0 ? name : name.substring(0, dot);
    }

    /** Freier Name fuer eine Kopie, etwa "foto-edited.png", dann "foto-edited-2.png". */
    public static Path copyName(Path file, String extension) {
        return freeName(file, "-edited", extension);
    }

    /** Freier Name neben der Datei, etwa "film-frame.png". */
    static Path freeName(Path file, String addition, String extension) {
        String base = baseName(file) + addition;
        Path p = file.resolveSibling(base + "." + extension);
        for (int i = 2; Files.exists(p); i++) p = file.resolveSibling(base + "-" + i + "." + extension);
        return p;
    }
}
