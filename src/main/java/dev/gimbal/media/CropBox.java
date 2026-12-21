package dev.gimbal.media;

/**
 * Der Rahmen zum Zuschneiden, in Bildpunkten. Reine Rechnung: ziehen, verschieben, Seitenverhaeltnis halten und dabei
 * im Bild bleiben. Bild- und Videobearbeitung benutzen ihn gemeinsam.
 */
public record CropBox(double x, double y, double width, double height) {
    /** Kleiner wird der Rahmen nicht. */
    static final double MIN = 8;

    /** Was man anfasst: dx und dy sagen, welche Kante mitgeht (-1 links/oben, 1 rechts/unten, 0 keine). */
    public enum Grip {
        NW(-1, -1), N(0, -1), NE(1, -1), E(1, 0), SE(1, 1), S(0, 1), SW(-1, 1), W(-1, 0), MOVE(0, 0);

        final int dx;
        final int dy;

        Grip(int dx, int dy) {
            this.dx = dx;
            this.dy = dy;
        }
    }

    public static CropBox full(double width, double height) {
        return new CropBox(0, 0, width, height);
    }

    /** Der groesste mittige Rahmen mit diesem Verhaeltnis. @param ratio Breite durch Hoehe, 0 = frei */
    public static CropBox centered(double width, double height, double ratio) {
        if (ratio <= 0) return full(width, height);
        double w = Math.min(width, height * ratio);
        double h = w / ratio;
        return new CropBox((width - w) / 2, (height - h) / 2, w, h);
    }

    /** Neu aufgezogen von (ax, ay) nach (bx, by), in welche Richtung auch immer. */
    public static CropBox between(double ax, double ay, double bx, double by, double ratio, double maxWidth, double maxHeight) {
        double x = clamp(ax, 0, maxWidth);
        double y = clamp(ay, 0, maxHeight);
        Grip corner = bx < x ? by < y ? Grip.NW : Grip.SW : by < y ? Grip.NE : Grip.SE;
        return new CropBox(x, y, 0, 0).drag(corner, bx - x, by - y, ratio, maxWidth, maxHeight);
    }

    /** Der Griff an dieser Stelle; null = ausserhalb. @param slack so nah muss man an einer Kante sein */
    public Grip gripAt(double px, double py, double slack) {
        if (px < x - slack || py < y - slack || px > x + width + slack || py > y + height + slack) return null;
        int h = Math.abs(px - x) <= slack ? -1 : Math.abs(px - x - width) <= slack ? 1 : 0;
        int v = Math.abs(py - y) <= slack ? -1 : Math.abs(py - y - height) <= slack ? 1 : 0;
        for (Grip g : Grip.values()) if (g.dx == h && g.dy == v) return g;
        return Grip.MOVE;
    }

    /**
     * Zieht den Griff um (mx, my).
     *
     * @param ratio Breite durch Hoehe, 0 = frei
     */
    public CropBox drag(Grip grip, double mx, double my, double ratio, double maxWidth, double maxHeight) {
        if (grip == Grip.MOVE) {
            return new CropBox(clamp(x + mx, 0, maxWidth - width), clamp(y + my, 0, maxHeight - height), width, height);
        }
        // Die gegenueberliegende Kante bleibt stehen; wird nur eine Seite gezogen, bleibt die andere Achse mittig
        double left = grip.dx < 0 ? clamp(x + mx, 0, x + width - MIN) : x;
        double right = grip.dx > 0 ? clamp(x + width + mx, x + MIN, maxWidth) : x + width;
        double top = grip.dy < 0 ? clamp(y + my, 0, y + height - MIN) : y;
        double bottom = grip.dy > 0 ? clamp(y + height + my, y + MIN, maxHeight) : y + height;
        double w = right - left;
        double h = bottom - top;
        if (ratio <= 0) return new CropBox(left, top, w, h);

        double anchorX = grip.dx < 0 ? x + width : grip.dx > 0 ? x : x + width / 2;
        double anchorY = grip.dy < 0 ? y + height : grip.dy > 0 ? y : y + height / 2;
        double roomX = room(grip.dx, anchorX, maxWidth);
        double roomY = room(grip.dy, anchorY, maxHeight);
        double wanted = grip.dx == 0 ? h * ratio : grip.dy == 0 ? w : Math.max(w, h * ratio);
        double nw = Math.min(Math.max(MIN, wanted), Math.min(roomX, roomY * ratio));
        double nh = nw / ratio;
        return new CropBox(place(grip.dx, anchorX, nw), place(grip.dy, anchorY, nh), nw, nh);
    }

    private static double room(int side, double anchor, double max) {
        return side < 0 ? anchor : side > 0 ? max - anchor : 2 * Math.min(anchor, max - anchor);
    }

    private static double place(int side, double anchor, double size) {
        return side < 0 ? anchor - size : side > 0 ? anchor : anchor - size / 2;
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(Math.max(min, max), v));
    }

    public ImageOps.Box toBox() {
        return new ImageOps.Box((int) Math.round(x), (int) Math.round(y), Math.max(1, (int) Math.round(width)), Math.max(1, (int) Math.round(height)));
    }
}
