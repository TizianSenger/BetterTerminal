package dev.gimbal.raw;

import java.awt.image.BufferedImage;

/** Dreht und spiegelt nach der Angabe, wie die Kamera gehalten wurde. */
final class Turn {
    private Turn() {}

    /** @param how Wert aus EXIF: 1 = richtig herum, 3 = auf dem Kopf, 6 = nach rechts, 8 = nach links, die anderen gespiegelt */
    static BufferedImage apply(BufferedImage in, int how) {
        if (how < 2 || how > 8) return in;
        int w = in.getWidth();
        int h = in.getHeight();
        int ow = how >= 5 ? h : w;
        int oh = how >= 5 ? w : h;
        int[] px = in.getRGB(0, 0, w, h, null, 0, w);
        int[] out = new int[px.length];
        for (int y = 0; y < oh; y++) {
            for (int x = 0; x < ow; x++) {
                int sx = switch (how) {
                    case 2, 3 -> w - 1 - x;
                    case 5, 6 -> y;
                    case 7, 8 -> w - 1 - y;
                    default -> x;
                };
                int sy = switch (how) {
                    case 3, 4 -> h - 1 - y;
                    case 6, 7 -> h - 1 - x;
                    case 5, 8 -> x;
                    default -> y;
                };
                out[y * ow + x] = px[sy * w + sx];
            }
        }
        BufferedImage turned = new BufferedImage(ow, oh, BufferedImage.TYPE_INT_ARGB);
        turned.setRGB(0, 0, ow, oh, out, 0, ow);
        return turned;
    }
}
