package dev.gimbal.terminal;

import com.jediterm.terminal.TerminalColor;
import com.jediterm.terminal.TextStyle;
import com.jediterm.terminal.util.CharUtils;
import dev.gimbal.core.Settings;
import dev.gimbal.core.Settings.CursorStyle;
import dev.gimbal.theme.Theme;
import javafx.scene.Node;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.FontPosture;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;

import java.util.HashMap;
import java.util.Map;
import java.util.function.DoubleSupplier;

/** Schrift, Farben und Raster des Terminals: rechnet Zellen in Pixel um und zeichnet Text. */
final class TerminalPainter {
    static final double PAD = 10;

    private final DoubleSupplier screenScale;

    // Schriftmasse
    private Font regular;
    private Font bold;
    private Font italic;
    private Font boldItalic;
    private double cellW = 8;
    private double cellH = 16;
    private double ascent = 12;

    // Farben
    private Color fg = Color.WHITE;
    private Color bg = Color.BLACK;
    private Color selectionColor = Color.GRAY;
    private final Color[] ansi = new Color[16];
    private final Map<Integer, Color> rgbCache = new HashMap<>();

    /** Zeichnet in der Aufloesung des Fensters, in dem das Element steht. */
    static TerminalPainter in(Node owner) {
        return new TerminalPainter(() -> owner.getScene() == null || owner.getScene().getWindow() == null ? 1
                : owner.getScene().getWindow().getOutputScaleX());
    }

    /** @param screenScale Skalierung des Bildschirms, damit Zellkanten auf ganzen Pixeln liegen */
    TerminalPainter(DoubleSupplier screenScale) {
        this.screenScale = screenScale;
    }

    void apply(Settings s, Theme t) {
        fg = Color.web(t.text());
        bg = Color.web(t.bg());
        selectionColor = Color.web(t.selection());
        for (int i = 0; i < 16; i++) ansi[i] = Color.web(t.ansi().get(i));

        String family = s.terminal.fontFamily;
        double size = s.terminal.fontSize;
        regular = Font.font(family, size);
        bold = Font.font(family, FontWeight.BOLD, size);
        italic = Font.font(family, FontPosture.ITALIC, size);
        boldItalic = Font.font(family, FontWeight.BOLD, FontPosture.ITALIC, size);
        Text probe = new Text("M".repeat(100));
        probe.setFont(regular);
        cellW = probe.getLayoutBounds().getWidth() / 100;
        double natural = probe.getLayoutBounds().getHeight();
        cellH = Math.max(1, Math.round(natural * s.terminal.lineHeight));
        ascent = Math.round(probe.getBaselineOffset() + (cellH - natural) / 2);
    }

    double cellWidth() { return cellW; }
    double cellHeight() { return cellH; }
    Color foreground() { return fg; }
    Color background() { return bg; }
    Color selection() { return selectionColor; }

    /** Breite und Hoehe des Cursors. */
    void shape(Rectangle cursor, CursorStyle style) {
        cursor.setWidth(style == CursorStyle.BAR ? 2 : cellW);
        cursor.setHeight(style == CursorStyle.UNDERLINE ? 2 : cellH);
    }

    double cursorY(int row, CursorStyle style) {
        return PAD + row * cellH + (style == CursorStyle.UNDERLINE ? cellH - 2 : 0);
    }

    private double snap(double v) {
        double scale = screenScale.getAsDouble();
        return Math.round(v * scale) / scale;
    }

    double x(int col) {
        return snap(PAD + col * cellW);
    }

    /** Zeichnet ein Stueck Text mit einheitlichem Stil ab Spalte {@code col}; {@code y} ist die Oberkante der Zeile. */
    void paintText(GraphicsContext g, String text, TextStyle style, int col, double y) {
        Color color = foreground(style);
        boolean isBold = style.hasOption(TextStyle.Option.BOLD);
        boolean isItalic = style.hasOption(TextStyle.Option.ITALIC);
        g.setFill(color);
        g.setStroke(color);
        g.setFont(isBold ? (isItalic ? boldItalic : bold) : isItalic ? italic : regular);
        double baseline = y + ascent;

        // ASCII am Stueck zeichnen; alles andere einzeln an seine Zelle, weil Ersatzschriften andere Breiten haben.
        int i = 0;
        int n = text.length();
        while (i < n) {
            char c = text.charAt(i);
            if (c >= ' ' && c < 0x7f) {
                int start = i;
                while (i < n && text.charAt(i) >= ' ' && text.charAt(i) < 0x7f) i++;
                String run = text.substring(start, i);
                if (!run.isBlank()) g.fillText(run, PAD + (col + start) * cellW, baseline);
                continue;
            }
            if (c != CharUtils.DWC && c != CharUtils.NUL_CHAR && c != 0xa0) {
                if (GlyphPainter.handles(c)) {
                    GlyphPainter.paint(g, c, x(col + i), y, x(col + i + 1), y + cellH);
                } else {
                    boolean pair = Character.isHighSurrogate(c) && i + 1 < n
                            && Character.isLowSurrogate(text.charAt(i + 1));
                    g.fillText(text.substring(i, i + (pair ? 2 : 1)), PAD + (col + i) * cellW, baseline);
                    if (pair) i++;
                }
            }
            i++;
        }
        if (style.hasOption(TextStyle.Option.UNDERLINED)) {
            double uy = Math.min(baseline + 2, y + cellH - 1);
            g.fillRect(x(col), uy, x(col + n) - x(col), 1);
        }
    }

    private Color foreground(TextStyle style) {
        Color c = style.hasOption(TextStyle.Option.INVERSE)
                ? resolve(style.getBackground(), bg) : resolve(style.getForeground(), fg);
        return style.hasOption(TextStyle.Option.DIM) ? c.deriveColor(0, 1, 1, 0.6) : c;
    }

    /** Hintergrund eines Stils, null fuer den normalen. */
    Color background(TextStyle style) {
        if (style.hasOption(TextStyle.Option.INVERSE)) return resolve(style.getForeground(), fg);
        return style.getBackground() == null ? null : resolve(style.getBackground(), bg);
    }

    private Color resolve(TerminalColor c, Color fallback) {
        if (c == null) return fallback;
        if (c.isIndexed()) return ansi[c.getColorIndex() & 15];
        com.jediterm.core.Color rgb = c.toColor();
        return rgbCache.computeIfAbsent(rgb.getRGB(), k -> Color.rgb(rgb.getRed(), rgb.getGreen(), rgb.getBlue()));
    }
}
