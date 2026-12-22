package dev.gimbal.raw;

/**
 * Was der Sensor gemessen hat, noch ohne Farben.
 *
 * @param samples 1 = je Punkt nur die Farbe seines Filters, 3 = Rot, Gruen und Blau sind schon da
 * @param values  Zeile fuer Zeile
 * @param pattern Farbe der Filter in einem Feld von zwei mal zwei Punkten, ab der Ecke der Daten: 0 rot, 1 gruen, 2 blau
 * @param black   je Stelle in diesem Feld der Wert fuer Schwarz
 * @param white   ab hier ist der Sensor gesaettigt
 * @param crop    der belichtete Teil: links, oben, Breite, Hoehe
 */
record Sensor(int width, int height, int samples, short[] values, int[] pattern, double[] black, double white, int[] crop) {
    /** @param area darf ueber den Rand hinausgehen */
    static Sensor of(int width, int height, int samples, short[] values, int[] pattern, double[] black, double white, int[] area) {
        int x = Math.max(0, Math.min(area[0], width - 2));
        int y = Math.max(0, Math.min(area[1], height - 2));
        // Ein Ausschnitt ohne Flaeche kann nur ein Fehler in der Datei sein; dann eben alles
        int[] crop = {x, y, area[2] < 2 ? width - x : Math.min(area[2], width - x), area[3] < 2 ? height - y : Math.min(area[3], height - y)};
        return new Sensor(width, height, samples, values, pattern, black, white, crop);
    }

    int color(int x, int y) {
        // X-Trans von Fujifilm: sechs mal sechs Felder statt zwei mal zwei
        if (pattern.length == 36) return pattern[(y % 6) * 6 + x % 6];
        return pattern[(y & 1) << 1 | x & 1];
    }

    /** True bei X-Trans; dann ergaenzt {@link XTrans} die Farben, nicht {@link Mosaic}. */
    boolean xTrans() {
        return pattern.length == 36;
    }

    /** 0 = schwarz, 1 = gesaettigt. */
    float value(int x, int y, int sample) {
        double dark = black[(y & 1) << 1 | x & 1];
        return (float) Math.max(0, ((values[(y * width + x) * samples + sample] & 0xFFFF) - dark) / (white - dark));
    }
}
