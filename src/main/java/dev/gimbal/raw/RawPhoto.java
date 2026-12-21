package dev.gimbal.raw;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/**
 * Ein Foto in den Rohdaten der Kamera. Gimbal entwickelt es selbst, ganz ohne fremdes Programm. Kennt es das Verfahren
 * einer Kamera nicht, bleibt das fertige JPEG, das in fast jeder solchen Datei steckt.
 *
 * <p>Alle Methoden rechnen lange und gehoeren in den Hintergrund.
 */
public final class RawPhoto {
    /** Endungen von Rohdaten. */
    public static final Set<String> EXTENSIONS = Set.of("dng", "cr2", "cr3", "nef", "nrw", "arw", "raf", "rw2", "orf", "pef", "srw", "rwl");
    private static final long LARGEST_FILE = 400L << 20;

    /**
     * @param exposure    in Blendenstufen, 0 = wie aufgenommen
     * @param temperature -1 kuehler bis 1 waermer
     * @param tint        -1 gruener bis 1 rosa
     */
    public record Settings(double exposure, double temperature, double tint) {
        public static final Settings NONE = new Settings(0, 0, 0);
    }

    /** null = nur das Vorschaubild */
    private final Developer developer;
    private final BufferedImage preview;
    private final String problem;

    private RawPhoto(Developer developer, BufferedImage preview, String problem) {
        this.developer = developer;
        this.preview = preview;
        this.problem = problem;
    }

    public static boolean handles(Path file) {
        String name = file.toString();
        return EXTENSIONS.contains(name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT));
    }

    public static RawPhoto open(Path file) throws IOException {
        if (Files.size(file) > LARGEST_FILE) throw new IOException("The file is too large.");
        return read(Files.readAllBytes(file));
    }

    /** Schnell und meist klein: das Bild, das die Kamera selbst gemacht hat; gibt es keins, das entwickelte. */
    public static BufferedImage preview(Path file) throws IOException {
        if (Files.size(file) > LARGEST_FILE) throw new IOException("The file is too large.");
        byte[] data = Files.readAllBytes(file);
        BufferedImage preview = Preview.largest(data);
        return preview == null ? read(data).develop(Settings.NONE) : Turn.apply(preview, turn(data));
    }

    static RawPhoto read(byte[] data) throws IOException {
        BufferedImage preview = Preview.largest(data);
        try {
            return new RawPhoto(new Developer(Makers.read(data), preview), null, "");
        } catch (IOException e) {
            if (preview == null) throw e;
            return new RawPhoto(null, Turn.apply(preview, turn(data)), e.getMessage());
        }
    }

    private static int turn(byte[] data) {
        try {
            return Tiff.read(data).first().whole(0x112, 1);
        } catch (IOException e) {
            return 1; // kein TIFF, etwa CR3 oder RAF
        }
    }

    /** True, wenn die Messwerte da sind; sonst gibt es nur das Vorschaubild der Kamera. */
    public boolean developed() {
        return developer != null;
    }

    /** Warum es nur das Vorschaubild gibt; sonst leer. */
    public String problem() {
        return problem;
    }

    public BufferedImage develop(Settings s) {
        return developer == null ? preview : developer.develop(s);
    }
}
