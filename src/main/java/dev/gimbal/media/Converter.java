package dev.gimbal.media;

import dev.gimbal.files.FileTypes;
import dev.gimbal.media.Ffmpeg.Info;
import dev.gimbal.media.VideoEdit.Boost;
import dev.gimbal.media.VideoPlan.Output;
import javafx.embed.swing.SwingFXUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.DoubleConsumer;

/** Speichert Bilder, Videos und Ton in einem anderen Format. Das Original bleibt immer liegen. Alles hier blockiert. */
final class Converter {
    enum Kind {
        IMAGE, VIDEO, SOUND;

        /** null = weder Bild noch Video noch Ton. */
        static Kind of(Path file) {
            return FileTypes.isImage(file) ? IMAGE : FileTypes.isVideo(file) ? VIDEO : FileTypes.isMedia(file) ? SOUND : null;
        }
    }

    private Converter() {}

    /** Formate zur Auswahl; ein Video kann auch nur seinen Ton hergeben. Ohne FFmpeg bleiben ein paar Bildformate. */
    static List<Object> targets(Kind kind) {
        if (kind == Kind.IMAGE) return List.copyOf(ImageFiles.Format.available());
        if (!Ffmpeg.available()) return List.of();
        return kind == Kind.SOUND ? List.copyOf(MediaFormat.forSound()) : List.copyOf(Arrays.asList(MediaFormat.values()));
    }

    static Path picture(Path source, ImageFiles.Format format, double quality, Style style) throws IOException {
        Path target = ImageFiles.freeName(source, "", format.extension());
        ImageFiles.write(Develop.apply(SwingFXUtils.fromFXImage(Pictures.read(source), null), style.grade()), target, format, quality);
        return target;
    }

    /** @param progress Anteil, der fertig ist, von 0 bis 1 */
    static Path media(Path source, Output out, Style style, Boost boost, Ffmpeg.Job job, DoubleConsumer progress) throws IOException {
        Info info = Ffmpeg.probe(source);
        if (out.format().soundOnly() && !info.sound()) throw new IOException("there is no sound in it");
        if (!out.format().soundOnly() && !info.video()) throw new IOException("there is no picture in it");
        Path target = ImageFiles.freeName(source, "", out.format().extension);
        run(target, temp -> VideoPlan.convert(info, style, boost, out, source, temp, Gpu.powers()), info.seconds(), job, progress);
        return target;
    }

    /** Haengt Videos aneinander, in dieser Reihenfolge. */
    static Path join(List<Path> sources, Output out, Ffmpeg.Job job, DoubleConsumer progress) throws IOException {
        return join(sources, out, 0, job, progress);
    }

    /** @param blend Sekunden Ueberblendung zwischen zwei Videos, 0 = harter Schnitt */
    static Path join(List<Path> sources, Output out, double blend, Ffmpeg.Job job, DoubleConsumer progress) throws IOException {
        List<Info> infos = new ArrayList<>();
        for (Path p : sources) {
            Info info = Ffmpeg.probe(p);
            if (!info.video()) throw new IOException("there is no picture in " + p.getFileName());
            infos.add(info);
        }
        Path target = ImageFiles.freeName(sources.get(0), "-joined", out.format().extension);
        run(target, temp -> VideoPlan.join(infos, sources, out, temp, blend), infos.stream().mapToDouble(Info::seconds).sum(), job, progress);
        return target;
    }

    @FunctionalInterface
    private interface Planning {
        VideoPlan to(Path temp);
    }

    /** Erst die fertige Datei bekommt ihren Namen; ein Abbruch hinterlaesst nichts. */
    private static void run(Path target, Planning plan, double seconds, Ffmpeg.Job job, DoubleConsumer progress) throws IOException {
        Path temp = Files.createTempFile(ImageFiles.folder(target), ".gimbal-", ".tmp");
        try {
            MediaFiles.run(plan.to(temp), job, done -> progress.accept(Math.min(1, done / Math.max(0.1, seconds))));
            MediaFiles.replace(target, temp);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
