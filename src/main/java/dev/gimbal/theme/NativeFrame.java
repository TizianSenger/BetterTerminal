package dev.gimbal.theme;

import com.sun.jna.CallbackReference;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LPARAM;
import com.sun.jna.platform.win32.WinDef.LRESULT;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinUser;
import com.sun.jna.win32.StdCallLibrary;
import javafx.stage.Stage;

import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Laesst die Szene unter die Windows-Titelleiste reichen, so wie Windows Terminal es macht: Die Tabs stehen dann ganz
 * oben. Das Fenster bleibt ein normales Windows-Fenster mit Rand, Schatten, Aero Snap und den Snap-Layouts am
 * Maximieren-Knopf; nur die Titelzeile zeichnet Gimbal selbst. Welche Stelle wie wirkt, sagt ein {@link Area}.
 * <p>
 * Die Fensterprozedur laeuft auf dem JavaFX-Thread, weil Glass dort die Windows-Nachrichten abholt.
 */
public final class NativeFrame {
    private static final Logger LOG = Logger.getLogger(NativeFrame.class.getName());

    /** Was an einer Stelle der Titelzeile liegt. */
    public enum Part { CLIENT, CAPTION, MAXIMIZE }

    /** Ordnet einen Punkt der Szene einer Wirkung zu; Koordinaten in der Szene. */
    @FunctionalInterface
    public interface Area {
        Part at(double sceneX, double sceneY);
    }

    /** Snap-Layouts zeigen sich nur, wenn Windows den Maximieren-Knopf kennt; also meldet ihn Gimbal und spiegelt den Zustand. */
    public interface MaximizeButton {
        void hover(boolean on);

        void pressed(boolean on);

        void click();
    }

    /** Muss public sein, damit JNA sie laden kann. */
    public interface Win extends StdCallLibrary {
        boolean IsZoomed(HWND hwnd);

        boolean ScreenToClient(HWND hwnd, Point point);

        boolean ClientToScreen(HWND hwnd, Point point);

        int GetDpiForWindow(HWND hwnd);

        int GetSystemMetricsForDpi(int index, int dpi);
    }

    /** POINT aus der Windows-API. */
    @Structure.FieldOrder({"x", "y"})
    public static final class Point extends Structure {
        public int x;
        public int y;
    }

    static final int WM_NCCALCSIZE = 0x0083;
    static final int WM_NCHITTEST = 0x0084;
    static final int WM_NCMOUSEMOVE = 0x00A0;
    static final int WM_NCLBUTTONDOWN = 0x00A1;
    static final int WM_NCLBUTTONUP = 0x00A2;
    static final int WM_NCLBUTTONDBLCLK = 0x00A3;
    static final int WM_NCMOUSELEAVE = 0x02A2;
    public static final int HTCLIENT = 1;
    public static final int HTCAPTION = 2;
    public static final int HTMAXBUTTON = 9;
    public static final int HTTOP = 12;
    private static final int GWLP_WNDPROC = -4;
    private static final int SM_CYSIZEFRAME = 33;
    private static final int SM_CXPADDEDBORDER = 92;
    private static final int SWP_FLAGS = 0x0001 | 0x0002 | 0x0004 | 0x0010 | 0x0020; // NOSIZE, NOMOVE, NOZORDER, NOACTIVATE, FRAMECHANGED

    private final Stage stage;
    private final HWND hwnd;
    private final Win win;
    private final Area area;
    private final MaximizeButton maximize;
    /** Fest referenziert, sonst raeumt der Garbage Collector den Rueckruf weg, waehrend Windows ihn noch aufruft. */
    private final WinUser.WindowProc proc = this::proc;
    /** Die Prozedur von Glass; bleibt bekannt, falls Windows nach {@link #restore()} noch einmal hier anklopft. */
    private Pointer original;
    private boolean active;
    private boolean overMaximize;

    private NativeFrame(Stage stage, HWND hwnd, Win win, Area area, MaximizeButton maximize) {
        this.stage = stage;
        this.hwnd = hwnd;
        this.win = win;
        this.area = area;
        this.maximize = maximize;
    }

    /**
     * Haengt sich in das sichtbare Fenster ein. Leer, wenn das nicht geht (anderes System, alte Windows-Version); dann
     * bleibt die normale Titelleiste.
     */
    public static Optional<NativeFrame> extend(Stage stage, Area area, MaximizeButton maximize) {
        if (!System.getProperty("os.name").startsWith("Windows")) return Optional.empty();
        try {
            HWND hwnd = NativeWindow.handle(stage);
            if (hwnd == null) return Optional.empty();
            NativeFrame frame = new NativeFrame(stage, hwnd, Native.load("user32", Win.class), area, maximize);
            frame.original = User32.INSTANCE.SetWindowLongPtr(hwnd, GWLP_WNDPROC, CallbackReference.getFunctionPointer(frame.proc));
            if (frame.original == null) return Optional.empty();
            frame.active = true;
            frame.refresh();
            return Optional.of(frame);
        } catch (LinkageError | RuntimeException e) {
            LOG.log(Level.FINE, "Titelleiste bleibt", e);
            return Optional.empty();
        }
    }

    /** Gibt die normale Titelleiste zurueck. */
    public void restore() {
        if (!active) return;
        active = false;
        User32.INSTANCE.SetWindowLongPtr(hwnd, GWLP_WNDPROC, original);
        refresh();
    }

    /** Windows rechnet den Rahmen neu, ohne das Fenster zu bewegen. */
    private void refresh() {
        User32.INSTANCE.SetWindowPos(hwnd, null, 0, 0, 0, 0, SWP_FLAGS);
    }

    /** Wie ein Klick auf das Kreuz von Windows: JavaFX fragt dann wie gewohnt nach, ob geschlossen werden darf. */
    public void close() {
        User32.INSTANCE.PostMessage(hwnd, WinUser.WM_CLOSE, new WPARAM(0), new LPARAM(0));
    }

    private LRESULT proc(HWND h, int msg, WPARAM wParam, LPARAM lParam) {
        Pointer next = original;
        if (!active) return User32.INSTANCE.CallWindowProc(next, h, msg, wParam, lParam);
        try {
            switch (msg) {
                case WM_NCCALCSIZE -> {
                    if (wParam.intValue() == 0) break;
                    // Erst rechnet Windows wie immer (Rand links, rechts, unten), dann bekommt die Szene die Titelzeile
                    int top = new Pointer(lParam.longValue()).getInt(4);
                    LRESULT r = User32.INSTANCE.CallWindowProc(next, h, msg, wParam, lParam);
                    // Maximiert ragt das Fenster um den Rand ueber den Bildschirm hinaus
                    new Pointer(lParam.longValue()).setInt(4, win.IsZoomed(h) ? top + border() : top);
                    return r;
                }
                case WM_NCHITTEST -> {
                    LRESULT r = User32.INSTANCE.CallWindowProc(next, h, msg, wParam, lParam);
                    if (r.intValue() != HTCLIENT) return r;
                    return new LRESULT(hit(lParam));
                }
                case WM_NCMOUSEMOVE -> {
                    hoverMaximize(wParam.intValue() == HTMAXBUTTON);
                    if (overMaximize) return new LRESULT(0);
                }
                case WM_NCMOUSELEAVE -> hoverMaximize(false);
                case WM_NCLBUTTONDOWN, WM_NCLBUTTONDBLCLK -> {
                    // Sonst malt Windows dort den alten Knopf
                    if (wParam.intValue() == HTMAXBUTTON) {
                        maximize.pressed(true);
                        return new LRESULT(0);
                    }
                }
                case WM_NCLBUTTONUP -> {
                    if (wParam.intValue() == HTMAXBUTTON) {
                        maximize.pressed(false);
                        maximize.click();
                        return new LRESULT(0);
                    }
                }
                default -> {
                    // alles andere wie gehabt
                }
            }
        } catch (RuntimeException e) {
            LOG.log(Level.FINE, "Titelleiste", e);
        }
        return User32.INSTANCE.CallWindowProc(next, h, msg, wParam, lParam);
    }

    private void hoverMaximize(boolean on) {
        if (on == overMaximize) return;
        overMaximize = on;
        maximize.hover(on);
        if (!on) maximize.pressed(false);
    }

    /** Wie breit Windows den Rand zum Ziehen macht, in Pixeln dieses Bildschirms. */
    private int border() {
        int dpi = win.GetDpiForWindow(hwnd);
        if (dpi <= 0) dpi = 96;
        return win.GetSystemMetricsForDpi(SM_CYSIZEFRAME, dpi) + win.GetSystemMetricsForDpi(SM_CXPADDEDBORDER, dpi);
    }

    private int hit(LPARAM lParam) {
        long l = lParam.longValue();
        Point p = new Point();
        p.x = (short) (l & 0xFFFF);
        p.y = (short) ((l >> 16) & 0xFFFF);
        if (!win.ScreenToClient(hwnd, p)) return HTCLIENT;
        // Ganz oben laesst sich das Fenster in der Hoehe ziehen, wie sonst am Rand
        if (p.y < border() && !win.IsZoomed(hwnd)) return HTTOP;
        double scale = stage.getRenderScaleY() > 0 ? stage.getRenderScaleY() : 1;
        return switch (area.at(p.x / scale, p.y / scale)) {
            case CAPTION -> HTCAPTION;
            case MAXIMIZE -> HTMAXBUTTON;
            case CLIENT -> HTCLIENT;
        };
    }

    /** Was Windows an diesem Punkt der Szene gemeldet bekommt, etwa {@link #HTCAPTION}; geht den ganzen Weg ueber Bildschirmpixel. Fuer Tests. */
    public int hitTest(double sceneX, double sceneY) {
        Point p = new Point();
        p.x = (int) Math.floor(sceneX * stage.getRenderScaleX());
        p.y = (int) Math.floor(sceneY * stage.getRenderScaleY());
        win.ClientToScreen(hwnd, p);
        return hit(new LPARAM(((long) (p.y & 0xFFFF) << 16) | (p.x & 0xFFFF)));
    }
}
