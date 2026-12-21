package dev.gimbal.media;

/**
 * Eine Gradationskurve durch fuenf Punkte in gleichem Abstand: links die Tiefen, rechts die Lichter. Dazwischen weich
 * und ohne Ueberschwingen, damit aus einem Verlauf nie Streifen werden.
 */
final class Curve {
    static final int POINTS = 5;
    /** So weit laesst sich ein Punkt hoechstens verschieben, als Anteil der Hoehe. */
    static final double REACH = 0.5;

    private final double[] y = new double[POINTS];
    private final double[] slope = new double[POINTS];
    private final boolean straight;

    /** @param offsets je Punkt von -1 bis 1, 0 = auf der Geraden */
    Curve(double... offsets) {
        boolean none = true;
        for (int i = 0; i < POINTS; i++) {
            y[i] = Grade.clamp(i / (POINTS - 1.0) + offsets[i] * REACH);
            none &= offsets[i] == 0;
        }
        straight = none;
        double[] step = new double[POINTS - 1];
        for (int i = 0; i < step.length; i++) step[i] = (y[i + 1] - y[i]) * (POINTS - 1);
        slope[0] = step[0];
        slope[POINTS - 1] = step[POINTS - 2];
        // Das harmonische Mittel haelt die Kurve zwischen zwei Punkten auf deren Hoehe
        for (int i = 1; i < POINTS - 1; i++) slope[i] = step[i - 1] * step[i] <= 0 ? 0 : 2 / (1 / step[i - 1] + 1 / step[i]);
    }

    double at(double x) {
        if (straight) return x;
        double p = Grade.clamp(x) * (POINTS - 1);
        int i = Math.min(POINTS - 2, (int) p);
        double t = p - i;
        double h = 1.0 / (POINTS - 1);
        double t2 = t * t;
        double t3 = t2 * t;
        return Grade.clamp((2 * t3 - 3 * t2 + 1) * y[i] + (t3 - 2 * t2 + t) * h * slope[i] + (3 * t2 - 2 * t3) * y[i + 1] + (t3 - t2) * h * slope[i + 1]);
    }
}
