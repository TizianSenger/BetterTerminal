package dev.gimbal.ai;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.DoubleConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Bilder verstehen und verbessern, ganz auf diesem Rechner: Es geht nichts ins Netz. Alle Methoden blockieren und lassen
 * sich ueber den {@link Job} abbrechen.
 */
public final class Vision {
    public static final String MISSING = "The AI models are missing. They come with the full Gimbal package.";
    private static final Logger LOG = Logger.getLogger(Vision.class.getName());
    /** Mehr Arbeitsspeicher als dieser Anteil soll das Rechnen nie belegen. */
    private static final double MEMORY = 0.6;
    /** Was gerade rechnet; endet Gimbal, darf nichts davon weiterlaufen. */
    private static final Set<Process> LIVE = ConcurrentHashMap.newKeySet();

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> LIVE.forEach(Process::destroyForcibly), "gimbal-ai-stop"));
    }

    private Vision() {}

    /** Ein Gesicht in Bildpunkten. Links und rechts so, wie man es im Bild sieht. */
    public record Face(double x, double y, double width, double height, double leftEyeX, double leftEyeY, double rightEyeX, double rightEyeY) {}

    /** Ein Auftrag, der sich abbrechen laesst, auch bevor er richtig laeuft. */
    public static final class Job {
        private Process process;
        private boolean cancelled;

        public synchronized void cancel() {
            cancelled = true;
            if (process != null) process.destroyForcibly();
        }

        public synchronized boolean cancelled() {
            return cancelled;
        }

        private synchronized Process start(ProcessBuilder builder) throws IOException {
            if (cancelled) throw new CancellationException();
            process = builder.start();
            return process;
        }
    }

    /** True, wenn alle Modelle da sind. */
    public static boolean available() {
        return Arrays.stream(Model.values()).allMatch(m -> m.find().isPresent());
    }

    /** Viermal so breit und hoch, mit neu gezeichneten Einzelheiten. */
    public static BufferedImage enlarge(BufferedImage image, Job job, DoubleConsumer progress) throws IOException {
        return run("enlarge", image, null, job, progress).image();
    }

    /** Fuellt, was in der Maske weiss ist, mit passendem Hintergrund. */
    public static BufferedImage remove(BufferedImage image, BufferedImage mask, Job job, DoubleConsumer progress) throws IOException {
        return run("fill", image, mask, job, progress).image();
    }

    /** Eine Maske so gross wie das Bild: weiss ist das Motiv, schwarz der Hintergrund. */
    public static BufferedImage subject(BufferedImage image, Job job, DoubleConsumer progress) throws IOException {
        return run("subject", image, null, job, progress).image();
    }

    public static List<Face> faces(BufferedImage image, Job job) throws IOException {
        return run("faces", image, null, job, p -> { }).faces();
    }

    // ---------------------------------------------------------------- Der Prozess

    /** @param image null, wenn die Aufgabe keins ergibt */
    private record Result(BufferedImage image, List<Face> faces) {}

    private static Result run(String task, BufferedImage image, BufferedImage mask, Job job, DoubleConsumer progress) throws IOException {
        if (!available()) throw new IOException(MISSING);
        Path folder = Files.createTempDirectory("gimbal-ai-");
        try {
            ImageIO.write(image, "png", folder.resolve("in.png").toFile());
            if (mask != null) ImageIO.write(mask, "png", folder.resolve("mask.png").toFile());
            List<Face> faces = new ArrayList<>();
            String failed = follow(job, new ProcessBuilder(command(task, folder)).redirectError(folder.resolve("errors.txt").toFile()), progress, faces);
            if (job.cancelled()) throw new CancellationException();
            if (failed != null) {
                // Die Fehlerausgabe kommt in der Kodierung von Windows; sie darf die eigentliche Meldung nicht verdecken
                String errors = new String(Files.readAllBytes(folder.resolve("errors.txt")), java.nio.charset.Charset.defaultCharset());
                LOG.log(Level.WARNING, "KI-Aufgabe {0} gescheitert: {1}", new Object[]{task, errors});
                throw new IOException(failed);
            }
            File out = folder.resolve("out.png").toFile();
            return new Result(out.exists() ? ImageIO.read(out) : null, faces);
        } finally {
            for (String name : new String[]{"in.png", "mask.png", "out.png", "errors.txt"}) Files.deleteIfExists(folder.resolve(name));
            Files.deleteIfExists(folder);
        }
    }

    /** @return was schiefging, null = nichts */
    private static String follow(Job job, ProcessBuilder builder, DoubleConsumer progress, List<Face> faces) throws IOException {
        Process p = job.start(builder);
        LIVE.add(p);
        String failed = null;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                String value = line.substring(line.indexOf(' ') + 1);
                if (line.startsWith("progress ")) progress.accept(Integer.parseInt(value) / 100.0);
                else if (line.startsWith("face ")) faces.add(Worker.readFace(value));
                else if (line.startsWith("failed ")) failed = value;
            }
            int code = p.waitFor();
            return failed == null && code != 0 ? "The calculation stopped with code " + code : failed;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw (CancellationException) new CancellationException().initCause(e);
        } finally {
            p.destroyForcibly();
            LIVE.remove(p);
        }
    }

    /** Dasselbe Java wie Gimbal, aber mit mehr Speicher und nur mit den Klassen, die es hier braucht. */
    static List<String> command(String task, Path folder) {
        Set<String> path = new LinkedHashSet<>();
        for (Class<?> c : new Class<?>[]{Worker.class, com.sun.jna.Native.class}) path.add(location(c));
        String bundle = dev.gimbal.core.Bundle.dir().map(Path::toString).orElse("");
        return List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx" + memory() + "m", "-XX:+UseParallelGC", "-Djava.awt.headless=true",
                "-Dgimbal.bundle=" + bundle, "-cp", String.join(File.pathSeparator, path), Worker.class.getName(), task, folder.toString());
    }

    private static long memory() {
        long all = ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os ? os.getTotalMemorySize() : 8L << 30;
        return Math.min(12_000, (long) (all * MEMORY) >> 20);
    }

    private static String location(Class<?> c) {
        try {
            return Path.of(c.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        } catch (URISyntaxException | RuntimeException e) {
            return System.getProperty("java.class.path");
        }
    }
}
