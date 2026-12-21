package dev.gimbal.ai;

import java.util.stream.IntStream;

/**
 * Eine Faltung: Jeder Ausgang ist eine gewichtete Summe der Umgebung in allen Eingaengen. Fast die ganze Zeit eines
 * Netzes steckt hier, deshalb rechnet {@link #run} ganze Zeilen auf einmal; das uebersetzt Java in Vektorbefehle.
 *
 * @param inputs Eingaenge je Gruppe
 */
record Convolution(int inputs, int outputs, int groups, int kernelHeight, int kernelWidth, int strideY, int strideX, int top, int left, int bottom, int right,
                   int dilationY, int dilationX) {
    /** Liest die Angaben aus dem Modell. @param weights Form der Gewichte: Ausgaenge, Eingaenge, Hoehe, Breite */
    static Convolution of(OnnxFile.Node node, int... weights) {
        int[] strides = node.numbers("strides", 1, 1);
        int[] pads = node.numbers("pads", 0, 0, 0, 0);
        int[] dilations = node.numbers("dilations", 1, 1);
        return new Convolution(weights[1], weights[0], (int) node.number("group", 1), weights[2], weights[3], strides[0], strides[1], pads[0], pads[1], pads[2], pads[3],
                dilations[0], dilations[1]);
    }

    int outHeight(int height) {
        return (height + top + bottom - dilationY * (kernelHeight - 1) - 1) / strideY + 1;
    }

    int outWidth(int width) {
        return (width + left + right - dilationX * (kernelWidth - 1) - 1) / strideX + 1;
    }

    /** So viele Multiplikationen kostet ein Bild dieser Groesse. */
    long work(int height, int width) {
        return (long) outHeight(height) * outWidth(width) * outputs * inputs * kernelHeight * kernelWidth;
    }

    /** @param bias null = keiner */
    float[] run(float[] in, int height, int width, float[] weights, float[] bias) {
        int oh = outHeight(height);
        int ow = outWidth(width);
        float[] out = new float[outputs * oh * ow];
        int perGroup = outputs / groups;
        IntStream.range(0, outputs * oh).parallel().forEach(task -> {
            int o = task / oh;
            int y = task % oh;
            float[] row = new float[ow];
            if (bias != null) java.util.Arrays.fill(row, bias[o]);
            int first = o / perGroup * inputs;
            for (int i = 0; i < inputs; i++) {
                for (int ky = 0; ky < kernelHeight; ky++) {
                    int yy = y * strideY - top + ky * dilationY;
                    if (yy < 0 || yy >= height) continue;
                    int line = ((first + i) * height + yy) * width;
                    int w = ((o * inputs + i) * kernelHeight + ky) * kernelWidth;
                    for (int kx = 0; kx < kernelWidth; kx++) addLine(row, in, line, kx * dilationX - left, width, weights[w + kx]);
                }
            }
            System.arraycopy(row, 0, out, task * ow, ow);
        });
        return out;
    }

    /** row[x] += in[x * strideX + shift] * weight, soweit das noch im Bild liegt. */
    private void addLine(float[] row, float[] in, int line, int shift, int width, float weight) {
        if (weight == 0) return;
        int from = shift >= 0 ? 0 : (-shift + strideX - 1) / strideX;
        int to = Math.min(row.length, width - 1 - shift < 0 ? 0 : (width - 1 - shift) / strideX + 1);
        int start = line + shift;
        if (strideX == 1) {
            for (int x = from; x < to; x++) row[x] += in[start + x] * weight;
        } else {
            for (int x = from; x < to; x++) row[x] += in[start + x * strideX] * weight;
        }
    }

    /**
     * Die Umkehrung, zum Vergroessern: Jeder Eingang verteilt sich auf seine Umgebung.
     *
     * @param weights hier Eingaenge, Ausgaenge, Hoehe, Breite; inputs und outputs sind entsprechend vertauscht
     * @param extra   zusaetzliche Zeilen und Spalten unten und rechts
     */
    Tensor spread(Tensor in, float[] weights, float[] bias, int... extra) {
        int height = in.shape[2];
        int width = in.shape[3];
        int from = outputs; // in den Gewichten steht der Eingang vorn
        int to = inputs;
        int oh = (height - 1) * strideY - top - bottom + dilationY * (kernelHeight - 1) + 1 + extra[0];
        int ow = (width - 1) * strideX - left - right + dilationX * (kernelWidth - 1) + 1 + extra[1];
        float[] source = in.floats();
        float[] out = new float[to * oh * ow];
        IntStream.range(0, to).parallel().forEach(o -> {
            if (bias != null) java.util.Arrays.fill(out, o * oh * ow, (o + 1) * oh * ow, bias[o]);
            for (int i = 0; i < from; i++) {
                for (int ky = 0; ky < kernelHeight; ky++) {
                    for (int kx = 0; kx < kernelWidth; kx++) {
                        float w = weights[((i * to + o) * kernelHeight + ky) * kernelWidth + kx];
                        for (int y = 0; y < height; y++) {
                            int yy = y * strideY - top + ky * dilationY;
                            if (yy < 0 || yy >= oh) continue;
                            for (int x = 0; x < width; x++) {
                                int xx = x * strideX - left + kx * dilationX;
                                if (xx >= 0 && xx < ow) out[(o * oh + yy) * ow + xx] += source[(i * height + y) * width + x] * w;
                            }
                        }
                    }
                }
            }
        });
        return Tensor.of(out, 1, to, oh, ow);
    }
}
