package dev.gimbal.theme;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.ptr.IntByReference;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Faerbt die Windows-Titelleiste passend zum Theme. So bleiben Snap-Layouts und Fensterraender
 * original, statt sie mit einem rahmenlosen Fenster nachzubauen. Auf anderen Systemen ohne Wirkung.
 */
public final class NativeWindow {
    private static final Logger LOG = Logger.getLogger(NativeWindow.class.getName());
    private static final int DWMWA_USE_IMMERSIVE_DARK_MODE = 20;
    private static final int DWMWA_CAPTION_COLOR = 35;
    private static final int DWMWA_TEXT_COLOR = 36;

    /** Muss public sein, damit JNA sie laden kann. */
    @SuppressWarnings("PMD.ImplicitFunctionalInterface") // JNA-Bibliothek, kein Lambda-Ziel
    public interface Dwm extends Library {
        int DwmSetWindowAttribute(HWND hwnd, int attribute, IntByReference value, int size);
    }

    /** Muss public sein, damit JNA sie laden kann. */
    @SuppressWarnings("PMD.ImplicitFunctionalInterface")
    public interface Foreground extends Library {
        boolean AllowSetForegroundWindow(int process);
    }

    private static final int ANY_PROCESS = -1;

    private NativeWindow() {}

    /** Windows laesst sonst nur das gerade benutzte Programm ein Fenster nach vorn holen. */
    public static void allowOthersToFront() {
        if (!System.getProperty("os.name").startsWith("Windows")) return;
        try {
            Native.load("user32", Foreground.class).AllowSetForegroundWindow(ANY_PROCESS);
        } catch (LinkageError | RuntimeException e) {
            LOG.log(Level.FINE, "Fenster darf nicht nach vorn", e);
        }
    }

    public static void applyTheme(Stage stage, Theme theme) {
        if (!System.getProperty("os.name").startsWith("Windows")) return;
        try {
            HWND hwnd = handle(stage);
            if (hwnd == null) return;
            Dwm dwm = Native.load("dwmapi", Dwm.class);
            set(dwm, hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, theme.dark() ? 1 : 0);
            set(dwm, hwnd, DWMWA_CAPTION_COLOR, colorRef(Color.web(theme.bg())));
            set(dwm, hwnd, DWMWA_TEXT_COLOR, colorRef(Color.web(theme.text())));
        } catch (Throwable t) {
            LOG.log(Level.FINE, "Titelleiste konnte nicht eingefaerbt werden", t);
        }
    }

    /** Das Windows-Fenster einer sichtbaren Stage; null, wenn es keines gibt. Nur unter Windows aufrufen. */
    static HWND handle(Stage stage) {
        // JavaFX gibt das Handle nicht heraus, also das Fenster ueber einen kurz eindeutigen Titel finden.
        String title = stage.getTitle();
        String marker = "gimbal-" + System.nanoTime();
        stage.setTitle(marker);
        try {
            return User32.INSTANCE.FindWindow(null, marker);
        } finally {
            stage.setTitle(title);
        }
    }

    private static void set(Dwm dwm, HWND hwnd, int attribute, int value) {
        dwm.DwmSetWindowAttribute(hwnd, attribute, new IntByReference(value), 4);
    }

    /** COLORREF ist 0x00bbggrr. */
    private static int colorRef(Color c) {
        int r = (int) Math.round(c.getRed() * 255);
        int g = (int) Math.round(c.getGreen() * 255);
        int b = (int) Math.round(c.getBlue() * 255);
        return b << 16 | g << 8 | r;
    }
}
