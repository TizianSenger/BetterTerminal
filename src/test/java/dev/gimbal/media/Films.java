package dev.gimbal.media;

import dev.gimbal.media.Ffmpeg.Info;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Kleine Videos fuer Tests, erzeugt mit FFmpeg. */
public final class Films {
    private Films() {}

    public static boolean available() {
        return Ffmpeg.available();
    }

    /** 4 s, 320 x 240, links rot, rechts blau, mit leisem Ton. */
    public static Path film(Path target) throws IOException {
        run(List.of("-f", "lavfi", "-i", "color=red:s=160x240:r=25:d=4,pad=320:240:0:0:blue", "-f", "lavfi", "-i", "sine=440:d=4,volume=0.05",
                "-c:v", "libopenh264", "-b:v", "500k", "-g", "25", "-pix_fmt", "yuv420p", "-c:a", "aac", target.toString()));
        return target;
    }

    /** 4 s, davon in der Mitte 2 s still. */
    public static Path talk(Path target) throws IOException {
        run(List.of("-f", "lavfi", "-i", "color=gray:s=320x240:r=25:d=4", "-f", "lavfi", "-i", "aevalsrc='0.4*sin(2000*t)*(lt(t,1)+gt(t,3))':d=4",
                "-c:v", "libopenh264", "-b:v", "300k", "-pix_fmt", "yuv420p", "-c:a", "aac", target.toString()));
        return target;
    }

    /** 60 s, so schwer zu kodieren, dass man es abbrechen kann. */
    public static void longFilm(Path target) throws IOException {
        run(List.of("-f", "lavfi", "-i", "testsrc2=s=1280x720:r=25:d=60", "-c:v", "libopenh264", "-b:v", "3M", target.toString()));
    }

    public static Path convert(Path source, Path target) throws IOException {
        run(List.of("-i", source.toString(), target.toString()));
        return target;
    }

    /** Etwa "320x240, 4 s, sound". */
    public static String describe(Path file) throws IOException {
        Info i = Ffmpeg.probe(file);
        return (i.video() ? i.width() + "x" + i.height() + ", " : "") + Math.round(i.seconds()) + " s, " + (i.sound() ? "sound" : "silent");
    }

    public static void run(List<String> arguments) throws IOException {
        Ffmpeg.run(arguments, new Ffmpeg.Job(), s -> { });
    }
}
