package dev.gimbal.ai;

import dev.gimbal.ai.Vision.Face;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Rechnet in einem eigenen Prozess: Die Modelle brauchen kurz viel Speicher, und ein Fehler im Grafiktreiber soll Gimbal
 * nicht mitreissen. Abbrechen heisst einfach, den Prozess zu beenden.
 *
 * <p>Aufruf: {@code Worker <Aufgabe> <Ordner>}. Im Ordner liegen in.png und je nach Aufgabe mask.png, dorthin kommt
 * out.png. Auf der Ausgabe steht je Zeile ein Wort und sein Wert: progress, card, face oder failed.
 */
final class Worker {
    private static final Logger LOG = Logger.getLogger(Worker.class.getName());

    private Worker() {}

    public static void main(String[] args) {
        PrintStream out = new PrintStream(System.out, true, StandardCharsets.UTF_8);
        try {
            boolean processor = args.length > 2 && "processor".equals(args[2]);
            work(args[0], Path.of(args[1]), processor ? null : OpenCl.open().orElse(null), out);
        } catch (OutOfMemoryError e) {
            out.println("failed There is not enough memory for this picture");
            System.exit(1);
        } catch (IOException | RuntimeException e) {
            LOG.log(Level.WARNING, "Aufgabe gescheitert", e); // geht auf die Fehlerausgabe, Vision liest sie
            out.println("failed " + e.getMessage());
            System.exit(1);
        }
    }

    static void work(String task, Path folder, OpenCl card, PrintStream out) throws IOException {
        out.println("card " + (card == null ? "" : card.name()));
        BufferedImage in = ImageIO.read(folder.resolve("in.png").toFile());
        DoubleConsumer progress = progress(out);
        try (Tasks tasks = new Tasks(card)) {
            BufferedImage made = switch (task) {
                case "enlarge" -> tasks.enlarge(in, progress);
                case "fill" -> tasks.fill(in, ImageIO.read(folder.resolve("mask.png").toFile()), progress);
                case "subject" -> tasks.subject(in, progress);
                case "faces" -> {
                    for (Face f : tasks.faces(in)) out.println("face " + write(f));
                    yield null;
                }
                default -> throw new IllegalArgumentException("unknown task " + task);
            };
            if (made != null) ImageIO.write(made, "png", folder.resolve("out.png").toFile());
        }
    }

    /** Meldet hoechstens jedes Prozent einmal. */
    private static DoubleConsumer progress(PrintStream out) {
        int[] last = {-1};
        return part -> {
            int percent = (int) (part * 100);
            if (percent <= last[0]) return;
            last[0] = percent;
            out.println("progress " + percent);
        };
    }

    static String write(Face f) {
        return String.format(Locale.ROOT, "%.1f %.1f %.1f %.1f %.1f %.1f %.1f %.1f", f.x(), f.y(), f.width(), f.height(), f.leftEyeX(), f.leftEyeY(), f.rightEyeX(), f.rightEyeY());
    }

    static Face readFace(String line) {
        List<Double> v = Arrays.stream(line.split(" ")).map(Double::valueOf).toList();
        return new Face(v.get(0), v.get(1), v.get(2), v.get(3), v.get(4), v.get(5), v.get(6), v.get(7));
    }
}
