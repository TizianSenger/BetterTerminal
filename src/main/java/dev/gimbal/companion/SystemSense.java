package dev.gimbal.companion;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Platform;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.COM.Unknown;
import com.sun.jna.platform.win32.Guid.GUID;
import com.sun.jna.platform.win32.Ole32;
import com.sun.jna.ptr.FloatByReference;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Achtet auf zwei Dinge im System: Kommt gerade Ton aus den Lautsprechern, und fuellt ein Spiel oder eine Praesentation
 * den ganzen Bildschirm? Vom Ton wird nur die Lautstaerke gelesen, nie der Inhalt, und nichts davon gespeichert.
 */
final class SystemSense {
    /** @param level Lautstaerke des Tons, 0 bis 1 */
    record State(boolean music, double level, boolean fullScreen) {}

    /**
     * Macht aus Lautstaerken die Aussage "Musik laeuft". Ein Hinweiston reicht nicht, und eine Pause zwischen zwei
     * Liedern beendet sie nicht.
     */
    static final class MusicDetector {
        private static final double SILENCE = 0.002;
        private static final double ON_AFTER = 3;
        private static final double OFF_AFTER = 6;
        private double heard;
        private double quiet;
        private boolean on;

        boolean add(double level, double seconds) {
            if (level > SILENCE) {
                heard += seconds;
                quiet = 0;
            } else {
                quiet += seconds;
                if (!on && quiet > 1) heard = 0;
            }
            if (!on && heard >= ON_AFTER) on = true;
            if (on && quiet >= OFF_AFTER) {
                on = false;
                heard = 0;
            }
            return on;
        }
    }

    private static final Logger LOG = Logger.getLogger(SystemSense.class.getName());
    private static final long STEP_MS = 250;

    private final Consumer<State> listener;
    private volatile boolean running = true;

    /** @param listener laeuft auf dem eigenen Thread, bei jeder Messung mit Ton und bei jeder Aenderung */
    SystemSense(Consumer<State> listener) {
        this.listener = listener;
        Thread.ofPlatform().daemon().name("gimbal-companion-sense").start(this::run);
    }

    void stop() {
        running = false;
    }

    private void run() {
        MusicDetector detector = new MusicDetector();
        State last = new State(false, 0, false);
        try (Meter meter = Platform.isWindows() ? new WindowsMeter() : new LinuxMeter()) {
            while (running) {
                double level = meter.level();
                State now = new State(detector.add(level, STEP_MS / 1000.0), level, fullScreen());
                if (now.music || now.music != last.music || now.fullScreen != last.fullScreen) listener.accept(now);
                last = now;
                Thread.sleep(STEP_MS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException | LinkageError e) {
            LOG.log(Level.WARNING, "Ton und Vollbild lassen sich hier nicht erkennen", e);
        }
    }

    // ---------------------------------------------------------------- Vollbild

    /** Muss public sein, damit JNA sie laden kann. */
    @SuppressWarnings("PMD.ImplicitFunctionalInterface") // JNA-Bibliothek, kein Lambda-Ziel
    public interface Shell extends Library {
        int SHQueryUserNotificationState(IntByReference state);
    }

    private static final int BUSY = 2;
    private static final int FULL_SCREEN_3D = 3;
    private static final int PRESENTATION = 4;

    private static boolean fullScreen() {
        if (!Platform.isWindows()) return false;
        IntByReference state = new IntByReference();
        int s = ShellHolder.SHELL.SHQueryUserNotificationState(state) == 0 ? state.getValue() : 0;
        return s == BUSY || s == FULL_SCREEN_3D || s == PRESENTATION;
    }

    private static final class ShellHolder {
        static final Shell SHELL = Native.load("shell32", Shell.class);
    }

    // ---------------------------------------------------------------- Ton

    private interface Meter extends AutoCloseable {
        double level();

        @Override
        void close();
    }

    /** Pegel des Standardgeraets ueber die Windows-Audioschnittstelle (IAudioMeterInformation). */
    private static final class WindowsMeter implements Meter {
        private static final GUID ENUMERATOR = new GUID("{BCDE0395-E52F-467C-8E3D-C4579291692E}");
        private static final GUID I_ENUMERATOR = new GUID("{A95664D2-9614-4F35-A746-DE8DB63617E6}");
        private static final GUID I_METER = new GUID("{C02216F6-8C67-4B5B-9D00-D008E73E0064}");
        private static final int CLSCTX_ALL = 23;
        /** So oft neu nachsehen, welches Geraet das Standardgeraet ist, etwa nach dem Einstecken eines Headsets. */
        private static final int RENEW_AFTER = 20;

        private final boolean initialized = Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_MULTITHREADED).intValue() >= 0;
        private Com meter;
        private int age;

        private static final class Com extends Unknown {
            Com(Pointer p) {
                super(p);
            }

            int call(int index, Object... args) {
                Object[] all = new Object[args.length + 1];
                all[0] = getPointer();
                System.arraycopy(args, 0, all, 1, args.length);
                return _invokeNativeInt(index, all);
            }
        }

        private static Com open() {
            PointerByReference p = new PointerByReference();
            if (Ole32.INSTANCE.CoCreateInstance(ENUMERATOR, null, CLSCTX_ALL, I_ENUMERATOR, p).intValue() != 0) return null;
            Com devices = new Com(p.getValue());
            try {
                // GetDefaultAudioEndpoint(eRender, eMultimedia); ohne Lautsprecher ein Fehler
                if (devices.call(4, 0, 1, p) != 0) return null;
                Com device = new Com(p.getValue());
                try {
                    return device.call(3, I_METER, CLSCTX_ALL, null, p) == 0 ? new Com(p.getValue()) : null; // Activate
                } finally {
                    device.Release();
                }
            } finally {
                devices.Release();
            }
        }

        @Override
        public double level() {
            if (meter == null || ++age > RENEW_AFTER) {
                release();
                meter = open();
                age = 0;
            }
            FloatByReference peak = new FloatByReference();
            return meter != null && meter.call(3, peak) == 0 ? peak.getValue() : 0; // GetPeakValue
        }

        private void release() {
            if (meter != null) meter.Release();
            meter = null;
        }

        @Override
        public void close() {
            release();
            if (initialized) Ole32.INSTANCE.CoUninitialize();
        }
    }

    /** Unter Linux nur, ob ueberhaupt ein Ausgabegeraet laeuft; die Lautstaerke verraet der Kernel nicht. */
    private static final class LinuxMeter implements Meter {
        @Override
        public double level() {
            try (DirectoryStream<Path> cards = Files.newDirectoryStream(Path.of("/proc/asound"), "card*")) {
                for (Path card : cards) {
                    try (DirectoryStream<Path> outputs = Files.newDirectoryStream(card, "pcm*p")) {
                        for (Path out : outputs) {
                            if (Files.readString(out.resolve("sub0/status")).contains("RUNNING")) return 0.3;
                        }
                    }
                }
            } catch (IOException e) {
                return 0; // keine Soundkarte
            }
            return 0;
        }

        @Override
        public void close() {
            // nichts offen
        }
    }
}
