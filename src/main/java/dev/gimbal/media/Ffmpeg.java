package dev.gimbal.media;

import dev.gimbal.core.Bundle;
import dev.gimbal.terminal.ShellRegistry;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.function.DoubleConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Ruft FFmpeg auf: das mitgelieferte, sonst eins aus dem PATH. Alles ausser {@link Job#cancel} blockiert. */
public final class Ffmpeg {
    public static final String MISSING = "FFmpeg is missing. It comes with the full Gimbal package, or install it so that it is on the PATH.";
    /** So viele Zeilen der Ausgabe bleiben fuer eine Fehlermeldung. */
    private static final int KEEP = 200;
    private static final Pattern DURATION = Pattern.compile("Duration: (\\d+):(\\d\\d):(\\d\\d(?:\\.\\d+)?)");
    private static final Pattern VIDEO = Pattern.compile("Stream #\\S+.*?: Video: (\\w+).*?, (\\d{2,5})x(\\d{2,5})");
    private static final Pattern RATE = Pattern.compile("([\\d.]+) fps");
    private static final Pattern ROTATION = Pattern.compile("rotation of (-?[\\d.]+) degrees");

    private Ffmpeg() {}

    static Optional<Path> find() {
        String exe = ShellRegistry.isWindows() ? "ffmpeg.exe" : "ffmpeg";
        return Bundle.resolve("ffmpeg", exe).or(() -> ShellRegistry.findOnPath(exe));
    }

    public static boolean available() {
        return find().isPresent();
    }

    /** Ein Auftrag, der sich abbrechen laesst, auch bevor er richtig laeuft. */
    static final class Job {
        private Process process;
        private boolean cancelled;

        synchronized void cancel() {
            cancelled = true;
            if (process != null) process.destroyForcibly();
        }

        synchronized boolean cancelled() {
            return cancelled;
        }

        private synchronized Process start(List<String> command) throws IOException {
            if (cancelled) throw new CancellationException();
            process = new ProcessBuilder(command).redirectErrorStream(true).redirectInput(ProcessBuilder.Redirect.PIPE).start();
            return process;
        }
    }

    /** Was in einer Datei steckt. @param width wie angezeigt, also schon gedreht; 0 = kein Bild */
    record Info(double seconds, String codec, int width, int height, double fps, boolean sound, boolean rotated) {
        boolean video() {
            return width > 0;
        }
    }

    static Info probe(Path file) throws IOException {
        List<String> lines = new ArrayList<>();
        // Ohne Ausgabedatei endet FFmpeg immer mit einem Fehler, die Angaben stehen trotzdem da
        execute(List.of("-i", file.toString()), new Job(), lines::add);
        Info info = parse(String.join("\n", lines));
        if (!info.video() && !info.sound()) throw new IOException("FFmpeg can't read this file");
        return info;
    }

    static Info parse(String text) {
        Matcher d = DURATION.matcher(text);
        double seconds = d.find() ? Integer.parseInt(d.group(1)) * 3600 + Integer.parseInt(d.group(2)) * 60 + Double.parseDouble(d.group(3)) : 0;
        String codec = "";
        int width = 0;
        int height = 0;
        double fps = 0;
        for (String line : text.split("\n")) {
            Matcher v = VIDEO.matcher(line);
            if (!v.find() || line.contains("(attached pic)")) continue; // das Titelbild eines Liedes ist kein Video
            codec = v.group(1);
            width = Integer.parseInt(v.group(2));
            height = Integer.parseInt(v.group(3));
            Matcher r = RATE.matcher(line);
            fps = r.find() ? Double.parseDouble(r.group(1)) : 0;
            break;
        }
        Matcher r = ROTATION.matcher(text);
        long angle = width > 0 && r.find() ? Math.round(Double.parseDouble(r.group(1))) : 0;
        boolean swap = Math.floorMod(angle, 180) == 90;
        return new Info(seconds, codec, swap ? height : width, swap ? width : height, fps > 0 ? fps : 25, text.contains(": Audio: "), angle != 0);
    }

    /**
     * Fuehrt FFmpeg aus.
     *
     * @param progress bekommt die Sekunden, die im Ergebnis schon fertig sind
     * @throws CancellationException nach {@link Job#cancel}
     */
    static void run(List<String> arguments, Job job, DoubleConsumer progress) throws IOException {
        List<String> all = new ArrayList<>(List.of("-y", "-v", "error", "-nostats", "-progress", "pipe:1"));
        all.addAll(arguments);
        Deque<String> last = new ArrayDeque<>();
        int code = execute(all, job, line -> {
            if (line.startsWith("out_time_us=")) {
                String value = line.substring("out_time_us=".length());
                if (value.matches("\\d+")) progress.accept(Long.parseLong(value) / 1e6);
            } else if (!line.matches("\\w+=.*")) {
                last.addLast(line);
                if (last.size() > KEEP) last.removeFirst();
            }
        });
        if (job.cancelled()) throw new CancellationException();
        if (code != 0) throw new IOException(last.isEmpty() ? "FFmpeg failed with code " + code : last.getFirst());
    }

    private static int execute(List<String> arguments, Job job, java.util.function.Consumer<String> output) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(find().orElseThrow(() -> new IOException(MISSING)).toString());
        command.add("-hide_banner");
        command.add("-nostdin");
        command.addAll(arguments);
        Process p = job.start(command);
        try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line = in.readLine(); line != null; line = in.readLine()) output.accept(line);
            return p.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        } finally {
            p.destroyForcibly();
        }
    }
}
