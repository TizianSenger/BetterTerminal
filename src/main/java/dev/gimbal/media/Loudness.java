package dev.gimbal.media;

import java.util.ArrayList;
import java.util.List;

/**
 * Empfundene Lautstaerke in LUFS nach ITU-R BS.1770: Hoehen zaehlen mehr, tiefes Brummen weniger, Pausen gar nicht.
 * So klingen eine leise Sprachnotiz und ein lauter Mitschnitt nach dem Angleichen gleich laut.
 */
final class Loudness {
    private Loudness() {}

    /** Ein Filter zweiter Ordnung je Kanal. */
    private static final class Filter {
        private final double b0;
        private final double b1;
        private final double b2;
        private final double a1;
        private final double a2;
        private double z1;
        private double z2;

        Filter(double b0, double b1, double b2, double a1, double a2) {
            this.b0 = b0;
            this.b1 = b1;
            this.b2 = b2;
            this.a1 = a1;
            this.a2 = a2;
        }

        double next(double x) {
            double y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            return y;
        }

        /** Hebt die Hoehen um 4 dB an, wie es der Kopf tut. Umgerechnet auf jede Abtastrate. */
        static Filter shelf(double rate) {
            double k = Math.tan(Math.PI * 1681.974450955533 / rate);
            double q = 0.7071752369554196;
            double vh = Math.pow(10, 3.999843853973347 / 20);
            double vb = Math.pow(vh, 0.4996667741545416);
            double a0 = 1 + k / q + k * k;
            return new Filter((vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0,
                    2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0);
        }

        /** Nimmt die Tiefen weg. */
        static Filter highPass(double rate) {
            double k = Math.tan(Math.PI * 38.13547087602444 / rate);
            double q = 0.5003270373238773;
            double a0 = 1 + k / q + k * k;
            return new Filter(1, -2, 1, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0);
        }
    }

    /** Minus unendlich, wenn nichts zu hoeren ist. */
    static double of(Take take) {
        int channels = take.channels();
        List<Filter[]> filters = new ArrayList<>();
        for (int c = 0; c < channels; c++) filters.add(new Filter[]{Filter.shelf(take.rate()), Filter.highPass(take.rate())});
        // Bloecke von 0,4 s, die sich zu drei Vierteln ueberlappen: vier Viertel zusammen sind ein Block
        int quarter = Math.max(1, Math.round(take.rate() / 10));
        List<Double> quarters = new ArrayList<>();
        double[] frame = new double[channels];
        double sum = 0;
        long length = take.length();
        for (long i = 0; i < length; i++) {
            take.frame(i, frame);
            for (int c = 0; c < channels; c++) {
                double y = filters.get(c)[1].next(filters.get(c)[0].next(frame[c]));
                sum += y * y;
            }
            if ((i + 1) % quarter == 0) {
                quarters.add(sum / quarter);
                sum = 0;
            }
        }
        if (quarters.size() < 4) { // kuerzer als ein Block: dann eben das, was da ist
            double all = quarters.stream().mapToDouble(d -> d * quarter).sum() + sum;
            return level(all / Math.max(1, length));
        }
        List<Double> blocks = new ArrayList<>();
        for (int i = 3; i < quarters.size(); i++) blocks.add((quarters.get(i) + quarters.get(i - 1) + quarters.get(i - 2) + quarters.get(i - 3)) / 4);
        double gate = level(mean(blocks, -70)) - 10;
        return level(mean(blocks, Math.max(-70, gate)));
    }

    private static double mean(List<Double> blocks, double above) {
        return blocks.stream().filter(b -> level(b) > above).mapToDouble(d -> d).average().orElse(0);
    }

    private static double level(double power) {
        return -0.691 + 10 * Math.log10(power);
    }
}
