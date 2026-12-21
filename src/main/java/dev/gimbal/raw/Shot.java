package dev.gimbal.raw;

/**
 * Eine gelesene Aufnahme: die Messwerte und was man braucht, um daraus Farben zu machen.
 *
 * @param balance so viel staerker zaehlen Rot, Gruen und Blau im Licht der Aufnahme; null = unbekannt
 * @param matrix  von XYZ in die Farben der Kamera
 * @param turn    Lage nach EXIF, 1 = richtig herum
 */
record Shot(Sensor sensor, double[] balance, double[] matrix, int turn) {}
