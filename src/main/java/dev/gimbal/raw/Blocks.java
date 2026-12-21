package dev.gimbal.raw;

import dev.gimbal.raw.Tiff.Bytes;
import dev.gimbal.raw.Tiff.Entry;
import dev.gimbal.raw.Tiff.Folder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.stream.IntStream;

/** Setzt die Sensorwerte aus den Streifen oder Kacheln einer TIFF-Datei zusammen. */
final class Blocks {
    static final int NONE = 1;
    static final int LOSSLESS = 7;

    private final Bytes bytes;
    private final int width;
    private final int height;
    private final int samples;
    private final int bits;
    private final int compression;
    private final Entry offsets;
    private final Entry sizes;
    private final int blockWidth;
    private final int blockHeight;
    private final short[] out;

    private Blocks(Bytes bytes, Folder f) throws IOException {
        this.bytes = bytes;
        width = f.whole(0x100, 0);
        height = f.whole(0x101, 0);
        samples = f.whole(0x115, 1);
        compression = f.whole(0x103, NONE);
        boolean tiles = f.has(0x144);
        offsets = f.get(tiles ? 0x144 : 0x111);
        sizes = f.get(tiles ? 0x145 : 0x117);
        blockWidth = tiles ? f.whole(0x142, width) : width;
        blockHeight = tiles ? f.whole(0x143, height) : Math.min(height, f.whole(0x116, height) & Integer.MAX_VALUE);
        // Sony und Nikon schreiben 12 oder 14 Bit oft in ganze 16-Bit-Zahlen und geben trotzdem 12 oder 14 an
        boolean roomy = sizes != null && sizes.count() > 0 && sizes.whole(0) >= 2L * blockWidth * blockHeight * samples;
        bits = roomy ? 16 : f.whole(0x102, 16);
        if (width <= 0 || height <= 0 || blockWidth <= 0 || blockHeight <= 0 || offsets == null || sizes == null || samples != 1 && samples != 3
                || bits > 16 || (long) width * height * samples > Integer.MAX_VALUE / 2) throw new IOException("The file is damaged.");
        out = new short[width * height * samples];
    }

    static short[] read(Bytes bytes, Folder f) throws IOException {
        Blocks b = new Blocks(bytes, f);
        int across = (b.width + b.blockWidth - 1) / b.blockWidth;
        try {
            IntStream.range(0, Math.min(b.offsets.count(), b.sizes.count())).parallel().forEach(i -> {
                try {
                    b.block(i % across * b.blockWidth, i / across * b.blockHeight, (int) b.offsets.whole(i), (int) b.sizes.whole(i));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
        return b.out;
    }

    private void block(int left, int top, int at, int size) throws IOException {
        int end = Math.min(bytes.data().length, at + size);
        switch (compression) {
            case NONE -> plain(left, top, at);
            case LOSSLESS -> lossless(left, top, LosslessJpeg.read(bytes.data(), at, end));
            default -> throw new IOException("This way of compressing raw photos is not supported yet.");
        }
    }

    private void lossless(int left, int top, LosslessJpeg j) {
        int row = blockWidth * samples;
        short[] in = j.values();
        // Sony legt vier Punkte als Quadrat ab, alle anderen nebeneinander
        boolean squares = j.parts() == 4 && samples == 1 && j.width() * 2 == blockWidth;
        for (int i = 0; i < in.length; i++) {
            if (squares) put(left, top, i / 4 % j.width() * 2 + (i & 1), i / 4 / j.width() * 2 + (i >> 1 & 1), in[i]);
            else put(left, top, i % row, i / row, in[i]);
        }
    }

    private void plain(int left, int top, int at) throws IOException {
        int row = blockWidth * samples;
        int bytesPerRow = (row * bits + 7) / 8; // jede Zeile faengt mit einem neuen Byte an
        for (int y = 0; y < Math.min(blockHeight, height - top); y++) {
            int from = at + y * bytesPerRow;
            LosslessJpeg.Bits in = new LosslessJpeg.Bits(bytes.data(), from, bytes.data().length, false);
            for (int x = 0; x < row; x++) put(left, top, x, y, (short) (bits == 16 ? bytes.u16(from + 2L * x) : in.get(bits)));
        }
    }

    /** @param x Wert in der Zeile des Blocks; Kacheln am Rand stehen ueber das Bild hinaus */
    private void put(int left, int top, int x, int y, short value) {
        int column = left * samples + x;
        if (column < width * samples && top + y < height) out[(top + y) * width * samples + column] = value;
    }
}
