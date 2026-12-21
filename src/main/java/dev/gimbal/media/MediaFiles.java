package dev.gimbal.media;

import com.sun.nio.file.ExtendedOpenOption;
import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.files.FileTypes;

import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.stream.Stream;

/** Ton- und Videodateien lesen, schreiben und ersetzen. Alles hier blockiert, ausser {@link #discard}. */
public final class MediaFiles {
    private static final int RELEASE_TRIES = 40;

    private MediaFiles() {}

    // ---------------------------------------------------------------- Ersetzen

    /** Setzt eine fertige Datei an die Stelle einer anderen, auch wenn die gerade noch abgespielt wurde. */
    static void replace(Path target, Path finished) throws IOException {
        release(target);
        ImageFiles.replace(target, finished);
    }

    /**
     * JavaFX gibt eine abgespielte Datei auch nach dispose() erst frei, wenn die Speicherbereinigung laeuft; unter Windows
     * laesst sie sich bis dahin nicht ersetzen. Stoesst sie an und wartet kurz. Klappt es nicht, meldet das Ersetzen den Grund.
     */
    @SuppressWarnings("PMD.DoNotCallGarbageCollectionExplicitly") // der einzige Weg, siehe oben
    private static void release(Path file) {
        if (File.separatorChar != '\\') return; // anderswo sperrt eine offene Datei nichts
        for (int i = 0; i < RELEASE_TRIES && Files.exists(file); i++) {
            try {
                // Nur exklusiv: Sonst gelingt das Oeffnen, obwohl sich die Datei noch nicht ersetzen laesst
                FileChannel.open(file, StandardOpenOption.WRITE, ExtendedOpenOption.NOSHARE_READ, ExtendedOpenOption.NOSHARE_WRITE, ExtendedOpenOption.NOSHARE_DELETE).close();
                return;
            } catch (IOException e) {
                System.gc();
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** Fuehrt einen Aufruf aus; die Dateien, die er braucht, liegen so lange in einem eigenen Ordner. */
    static void run(VideoPlan plan, Ffmpeg.Job job, DoubleConsumer progress) throws IOException {
        if (plan.files().isEmpty()) {
            Ffmpeg.run(plan.arguments(), job, progress);
            return;
        }
        Path folder = Files.createTempDirectory("gimbal-video-");
        try {
            for (var file : plan.files().entrySet()) Files.write(folder.resolve(file.getKey()), file.getValue().bytes());
            Ffmpeg.run(plan.arguments(), folder, job, progress);
        } finally {
            for (String name : plan.files().keySet()) Files.deleteIfExists(folder.resolve(name));
            Files.deleteIfExists(folder);
        }
    }

    // ---------------------------------------------------------------- Vorschau

    /** Eine Fassung, die JavaFX abspielen kann. Wer sie holt, raeumt sie mit {@link #discard} weg. */
    public static Path preview(Path file, Path folder) throws IOException {
        Ffmpeg.Info info = Ffmpeg.probe(file);
        Path temp = temp(folder, info.video() ? ".mp4" : ".wav");
        try {
            Ffmpeg.run(VideoPlan.preview(info, file, temp).arguments(), new Ffmpeg.Job(), s -> { });
            return temp;
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(temp);
            throw e;
        }
    }

    static Path temp(Path folder, String ending) throws IOException {
        Files.createDirectories(folder);
        sweep(folder);
        return Files.createTempFile(folder, "preview-", ending);
    }

    /** Nach einem Absturz bleiben Vorschauen liegen; was aelter als ein Tag ist, braucht niemand mehr. */
    private static void sweep(Path folder) throws IOException {
        Instant old = Instant.now().minus(Duration.ofDays(1));
        List<Path> all;
        try (Stream<Path> files = Files.list(folder)) {
            all = files.filter(p -> Texts.name(p).startsWith("preview-")).toList();
        }
        for (Path p : all) {
            try {
                if (Files.getLastModifiedTime(p).toInstant().isBefore(old)) Files.deleteIfExists(p);
            } catch (IOException e) {
                // noch in Benutzung oder schon weg; beim naechsten Mal
            }
        }
    }

    /** Raeumt eine Vorschau im Hintergrund weg. */
    public static void discard(Path temp) {
        Async.run(() -> {
            release(temp);
            try {
                Files.deleteIfExists(temp);
            } catch (IOException e) {
                // sweep holt es nach
            }
        });
    }

    // ---------------------------------------------------------------- Ton

    static Sound readSound(Path file, Path folder) throws IOException {
        if ("wav".equals(FileTypes.extension(file))) return Sound.read(file);
        Path temp = temp(folder, ".wav");
        try {
            Ffmpeg.run(List.of("-i", file.toString(), "-map", "0:a:0", "-c:a", "pcm_s16le", "-f", "wav", temp.toString()), new Ffmpeg.Job(), s -> { });
            return Sound.read(temp);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Rechnet Klang und Tempo in eine Aufnahme ein. @param file aus dieser Datei stammt sie */
    static Sound effects(Path file, Sound sound, AudioEdit.State state, long frames, Path folder) throws IOException {
        if (state.effects().none() && Double.compare(state.speed(), 1) == 0) return sound;
        int rate = Math.round(sound.rate());
        List<String> filters = new ArrayList<>(List.of("aresample=" + rate));
        filters.addAll(state.effects().filters(rate));
        filters.add(String.format(Locale.ROOT, "atempo=%.4f", state.speed()));
        filters.add("apad"); // auf den Wert genau so lang, sonst passten die Schnitte nicht mehr
        filters.add("atrim=end_sample=" + frames);
        Path temp = temp(folder, ".wav");
        try {
            Ffmpeg.run(List.of("-i", file.toString(), "-map", "0:a:0", "-af", String.join(",", filters), "-ar", String.valueOf(rate), "-ac", String.valueOf(sound.channels()),
                    "-c:a", sound.format().getSampleSizeInBits() > 16 ? "pcm_s24le" : "pcm_s16le", "-f", "wav", temp.toString()), new Ffmpeg.Job(), s -> { });
            return Sound.read(temp);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** Welche Endungen {@link #writeSound} schreiben kann; ohne FFmpeg nur WAV. */
    static List<String> writable() {
        return Ffmpeg.available() ? MediaFormat.forSound().stream().map(f -> f.extension).toList() : List.of("wav");
    }

    /** @param original Titel und Interpret kommen von hier; null = keine */
    static void writeSound(Sound sound, AudioEdit.State state, Path target, Path original) throws IOException {
        String extension = FileTypes.extension(target);
        if (!writable().contains(extension)) throw new IOException("Gimbal can't write ." + extension + " files");
        if ("wav".equals(extension)) {
            AudioEdit.write(sound, state, target);
            return;
        }
        Path folder = ImageFiles.folder(target);
        Path wav = Files.createTempFile(folder, ".gimbal-", ".wav");
        Path done = Files.createTempFile(folder, ".gimbal-", ".tmp");
        try {
            AudioEdit.write(sound, state, wav);
            List<String> a = new ArrayList<>(List.of("-i", wav.toString()));
            if (original != null) a.addAll(List.of("-i", original.toString(), "-map_metadata", "1"));
            a.addAll(List.of("-map", "0:a"));
            MediaFormat format = MediaFormat.of(extension);
            a.addAll(format.soundCodec());
            a.addAll(format.container());
            a.add(done.toString());
            Ffmpeg.run(a, new Ffmpeg.Job(), s -> { });
            replace(target, done);
        } finally {
            Files.deleteIfExists(wav);
            Files.deleteIfExists(done);
        }
    }
}
