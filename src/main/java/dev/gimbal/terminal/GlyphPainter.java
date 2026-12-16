package dev.gimbal.terminal;

import javafx.scene.canvas.GraphicsContext;

/**
 * Zeichnet Block-, Rahmen- und Powerline-Zeichen selbst. Als Schriftzeichen haetten sie bei
 * groesserem Zeilenabstand Luecken, und Powerline-Zeichen fehlen in den meisten Schriften ganz.
 */
final class GlyphPainter {
    private GlyphPainter() {}

    /** Arme je Rahmenzeichen ab U+2500: links, rechts, oben, unten; 0 = keiner, 1 = duenn, 2 = dick, 3 = doppelt. */
    private static final String LINES =
            // U+2500..U+250B (gestrichelte Linien werden durchgezogen gezeichnet)
            "1100 2200 0011 0022 1100 2200 0011 0022 1100 2200 0011 0022 "
            // U+250C..U+251B Ecken
            + "0101 0201 0102 0202 1001 2001 1002 2002 0110 0210 0120 0220 1010 2010 1020 2020 "
            // U+251C..U+252B
            + "0111 0211 0121 0112 0122 0221 0212 0222 1011 2011 1021 1012 1022 2021 2012 2022 "
            // U+252C..U+253B
            + "1101 2101 1201 2201 1102 2102 1202 2202 1110 2110 1210 2210 1120 2120 1220 2220 "
            // U+253C..U+254B
            + "1111 2111 1211 2211 1121 1112 1122 2121 1221 2112 1212 2221 2212 2122 1222 2222 "
            // U+254C..U+254F
            + "1100 2200 0011 0022 "
            // U+2550..U+256C doppelte Linien
            + "3300 0033 0301 0103 0303 3001 1003 3003 0310 0130 0330 3010 1030 3030 "
            + "0311 0133 0333 3011 1033 3033 3301 1103 3303 3310 1130 3330 3311 1133 3333 "
            // U+256D..U+2570 abgerundete Ecken
            + "0101 1001 1010 0110 "
            // U+2571..U+2573 Diagonalen: nicht hier
            + "0000 0000 0000 "
            // U+2574..U+257F halbe Linien
            + "1000 0010 0100 0001 2000 0020 0200 0002 1200 0012 2100 0021";
    private static final String[] ARMS = LINES.split(" ");

    static boolean handles(char c) {
        return c >= 0x2500 && c <= 0x2570 || c >= 0x2574 && c <= 0x259F || c >= 0xE0B0 && c <= 0xE0B3;
    }

    /** Fuellfarbe und Linienfarbe muessen gesetzt sein. Zellkanten liegen schon auf ganzen Pixeln. */
    static void paint(GraphicsContext g, char c, double x0, double y0, double x1, double y1) {
        if (c >= 0xE0B0) {
            powerline(g, c, x0, y0, x1, y1);
        } else if (c >= 0x2580) {
            block(g, c, x0, y0, x1, y1);
        } else {
            lines(g, ARMS[c - 0x2500], x0, y0, x1, y1);
        }
    }

    private static void powerline(GraphicsContext g, char c, double x0, double y0, double x1, double y1) {
        double my = (y0 + y1) / 2;
        boolean right = c <= 0xE0B1;
        double[] xs = right ? new double[]{x0, x1, x0} : new double[]{x1, x0, x1};
        double[] ys = {y0, my, y1};
        if (c == 0xE0B0 || c == 0xE0B2) {
            g.fillPolygon(xs, ys, 3);
        } else {
            g.setLineWidth(1);
            g.strokePolyline(xs, ys, 3);
        }
    }

    private static void lines(GraphicsContext g, String arms, double x0, double y0, double x1, double y1) {
        double thin = Math.max(1, Math.round((y1 - y0) / 16));
        double cx = Math.floor((x0 + x1) / 2);
        double cy = Math.floor((y0 + y1) / 2);
        for (int i = 0; i < 4; i++) {
            char weight = arms.charAt(i);
            if (weight == '0') continue;
            double w = weight == '2' ? thin * 2 : thin;
            if (weight == '3') {
                arm(g, i, x0, y0, x1, y1, cx, cy - (i < 2 ? thin : 0), w, i < 2 ? 0 : -thin, thin);
                arm(g, i, x0, y0, x1, y1, cx, cy + (i < 2 ? thin : 0), w, i < 2 ? 0 : thin, thin);
            } else {
                arm(g, i, x0, y0, x1, y1, cx, cy, w, 0, 0);
            }
        }
    }

    private static void arm(GraphicsContext g, int side, double x0, double y0, double x1, double y1,
                            double cx, double cy, double w, double shiftX, double overlap) {
        double x = cx + shiftX;
        switch (side) {
            case 0 -> g.fillRect(x0, cy, x - x0 + w + overlap, w);
            case 1 -> g.fillRect(x - overlap, cy, x1 - x + overlap, w);
            case 2 -> g.fillRect(x, y0, w, cy - y0 + w + overlap);
            default -> g.fillRect(x, cy - overlap, w, y1 - cy + overlap);
        }
    }

    private static void block(GraphicsContext g, char c, double x0, double y0, double x1, double y1) {
        double w = x1 - x0;
        double h = y1 - y0;
        double mx = Math.round(x0 + w / 2);
        double my = Math.round(y0 + h / 2);
        if (c == 0x2580) {
            g.fillRect(x0, y0, w, my - y0);
        } else if (c <= 0x2588) {
            double top = Math.round(y1 - h * (c - 0x2580) / 8.0);
            g.fillRect(x0, top, w, y1 - top);
        } else if (c <= 0x258F) {
            g.fillRect(x0, y0, Math.max(1, w * (0x2590 - c) / 8.0), h);
        } else if (c == 0x2590) {
            g.fillRect(mx, y0, x1 - mx, h);
        } else if (c <= 0x2593) {
            double old = g.getGlobalAlpha();
            g.setGlobalAlpha(old * (c - 0x2590) * 0.25);
            g.fillRect(x0, y0, w, h);
            g.setGlobalAlpha(old);
        } else if (c == 0x2594) {
            g.fillRect(x0, y0, w, Math.max(1, Math.round(h / 8)));
        } else if (c == 0x2595) {
            g.fillRect(x1 - Math.max(1, w / 8), y0, Math.max(1, w / 8), h);
        } else {
            // Quadranten: Bit 1 = oben links, 2 = oben rechts, 4 = unten links, 8 = unten rechts
            int[] masks = {4, 8, 1, 13, 9, 7, 11, 2, 6, 14};
            int m = masks[c - 0x2596];
            if ((m & 1) != 0) g.fillRect(x0, y0, mx - x0, my - y0);
            if ((m & 2) != 0) g.fillRect(mx, y0, x1 - mx, my - y0);
            if ((m & 4) != 0) g.fillRect(x0, my, mx - x0, y1 - my);
            if ((m & 8) != 0) g.fillRect(mx, my, x1 - mx, y1 - my);
        }
    }
}
