package dev.gimbal.terminal;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.win32.StdCallLibrary;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Kindprozesse erben unter Windows, ob Strg+C ignoriert wird. Startet jemand Gimbal aus einer IDE oder im
 * Hintergrund, waere Strg+C sonst in allen Shells wirkungslos.
 */
public final class ConsoleSignals {
    private static final Logger LOG = Logger.getLogger(ConsoleSignals.class.getName());

    /** Muss public sein, damit JNA sie laden kann. */
    @SuppressWarnings("PMD.ImplicitFunctionalInterface") // JNA-Bibliothek, kein Lambda-Ziel
    public interface Kernel extends StdCallLibrary {
        boolean SetConsoleCtrlHandler(Pointer handler, boolean add);
    }

    private ConsoleSignals() {}

    public static void enableCtrlC() {
        if (!ShellRegistry.isWindows()) return;
        try {
            Native.load("kernel32", Kernel.class).SetConsoleCtrlHandler(null, false);
        } catch (Throwable t) {
            LOG.log(Level.WARNING, "Strg+C konnte nicht aktiviert werden", t);
        }
    }
}
