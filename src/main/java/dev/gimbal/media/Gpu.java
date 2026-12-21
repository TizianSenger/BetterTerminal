package dev.gimbal.media;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;

/**
 * Was die Grafikkarte dieses Rechners uebernehmen kann. Ausprobiert statt nachgeschlagen: Ein Treiber kann etwas
 * versprechen und dann doch scheitern. Die erste Frage dauert etwa eine Sekunde und gehoert in den Hintergrund.
 */
final class Gpu {
    /** So viele Karten werden der Reihe nach versucht; oft ist die erste nur die im Prozessor. */
    private static final int DEVICES = 3;

    /**
     * @param smooth  Karte, die Zwischenbilder rechnen kann, -1 = keine
     * @param enlarge Karte, die vergroessern kann, -1 = keine
     * @param encoder Verfahren der Karte fuer H.264, leer = keins
     */
    record Powers(int smooth, int enlarge, String encoder) {
        static final Powers NONE = new Powers(-1, -1, "");

        /** FFmpeg soll diese Karte fuer die Filter nehmen; gehoert vor alle Eingaben. */
        static List<String> use(int device) {
            return List.of("-init_hw_device", "vulkan=vk:" + device, "-filter_hw_device", "vk");
        }
    }

    private static Powers found;

    private Gpu() {}

    /** Blockiert beim ersten Mal. */
    static synchronized Powers powers() {
        if (found == null) found = Ffmpeg.available() ? new Powers(first(i -> smoothing(60)), first(i -> enlarging(128, 96)), encoder()) : Powers.NONE;
        return found;
    }

    private static int first(IntFunction<String> filter) {
        for (int i = 0; i < DEVICES; i++) {
            List<String> a = new ArrayList<>(Powers.use(i));
            a.addAll(List.of("-f", "lavfi", "-i", "testsrc2=s=256x192:r=15:d=0.4", "-vf", filter.apply(i), "-f", "null", "-"));
            if (works(a)) return i;
        }
        return -1;
    }

    private static String encoder() {
        for (String name : new String[]{"h264_nvenc", "h264_amf"}) {
            if (works(List.of("-f", "lavfi", "-i", "testsrc2=s=640x360:r=25:d=0.2", "-pix_fmt", "yuv420p", "-c:v", name, "-f", "null", "-"))) return name;
        }
        return "";
    }

    private static boolean works(List<String> arguments) {
        Path folder = null;
        try {
            folder = Files.createTempDirectory("gimbal-gpu-");
            Ffmpeg.run(arguments, folder, new Ffmpeg.Job(), s -> { });
            return true;
        } catch (IOException e) {
            return false; // genau das war die Frage
        } finally {
            try {
                if (folder != null) Files.deleteIfExists(folder);
            } catch (IOException e) {
                // ein leerer Ordner im Temp-Verzeichnis schadet nicht
            }
        }
    }

    /** Zwischenbilder aus der erkannten Bewegung, auf der Karte. */
    static String smoothing(double fps) {
        return "format=nv12,hwupload,fruc_vulkan=fps=" + number(fps) + ",hwdownload,format=nv12,format=yuv420p";
    }

    /** Vergroessern ohne Treppen und Doppelkanten, danach vorsichtig schaerfen. */
    static String enlarging(int width, int height) {
        return "format=yuv420p,hwupload,libplacebo=w=" + width + ":h=" + height + ":upscaler=ewa_lanczossharp,hwdownload,format=yuv420p,cas=0.5";
    }

    private static String number(double v) {
        return String.format(Locale.ROOT, "%.3f", v);
    }
}
