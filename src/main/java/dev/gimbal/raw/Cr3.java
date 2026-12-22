package dev.gimbal.raw;

import dev.gimbal.raw.Cameras.Camera;
import dev.gimbal.raw.Tiff.Entry;
import dev.gimbal.raw.Tiff.Folder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * CR3 von Canon: eine Datei im Format von MP4 (ISO BMFF). In "moov" stehen die Spuren; jede Spur mit Messwerten hat
 * einen Kasten CMP1 mit dem Kopf des Codecs und zeigt auf ihre Daten. Die Angaben der Kamera stehen in einem Kasten
 * von Canon als kleine TIFF-Dateien: CMT1 wie IFD0, CMT3 die Makernote mit Weissabgleich und Sensorrand.
 */
final class Cr3 {
    private static final int SENSOR_INFO = 0xE0;
    private static final int COLORS = 0x4001;

    private Cr3() {}

    static boolean is(byte[] d) {
        return d.length > 12 && "ftyp".equals(type(d, 4)) && "crx ".equals(type(d, 8));
    }

    private static String type(byte[] d, int at) {
        return new String(d, at, 4, StandardCharsets.ISO_8859_1);
    }

    /** Ein Kasten: wo er beginnt, wo sein Inhalt beginnt und wo er endet. */
    record Box(String type, int start, int body, int end) {}

    /** Die Kaesten zwischen from und to, ohne in sie hineinzusehen. */
    static List<Box> boxes(byte[] d, int from, int to) throws IOException {
        List<Box> out = new ArrayList<>();
        int at = from;
        while (at + 8 <= to) {
            long size = Crx.s32(d, at) & 0xFFFFFFFFL;
            String type = type(d, at + 4);
            int body = at + 8;
            if (size == 1) {
                if (at + 16 > to) break;
                size = (Crx.s32(d, at + 8) & 0xFFFFFFFFL) << 32 | Crx.s32(d, at + 12) & 0xFFFFFFFFL;
                body = at + 16;
            } else if (size == 0) {
                size = to - at;
            }
            if (size < body - at || at + size > to) throw new IOException("The file is damaged.");
            out.add(new Box(type, at, body, (int) (at + size)));
            at += (int) size;
        }
        return out;
    }

    private static Box child(byte[] d, Box parent, String type) throws IOException {
        for (Box b : boxes(d, parent.body(), parent.end())) if (b.type().equals(type)) return b;
        return null;
    }

    /** Eine Spur mit Messwerten: ihr Kopf und wo ihre Daten stehen. */
    record Track(Crx.Header header, long offset, long size) {}

    /** Die Spur mit den zeitbezogenen Angaben (CTMD): dort steht bei CR3 der Weissabgleich. */
    record Meta(long offset, long size) {}

    static Shot read(byte[] d) throws IOException {
        Box moov = null;
        for (Box b : boxes(d, 0, d.length)) if (b.type().equals("moov")) moov = b;
        if (moov == null) throw new IOException("The file is damaged.");
        Tiff ifd0 = null;
        Tiff maker = null;
        Track best = null;
        Meta meta = null;
        for (Box b : boxes(d, moov.body(), moov.end())) {
            if (b.type().equals("uuid") && b.body() + 16 <= b.end()) {
                // Canon: 85c0b687-820f-11e0-8111-f4ce462b6a48, darin CMT1 bis CMT4
                for (Box c : boxes(d, b.body() + 16, b.end())) {
                    if (c.type().equals("CMT1")) ifd0 = Tiff.read(Arrays.copyOfRange(d, c.body(), c.end()));
                    if (c.type().equals("CMT3")) maker = Tiff.read(Arrays.copyOfRange(d, c.body(), c.end()));
                }
            } else if (b.type().equals("trak")) {
                Track t = track(d, b);
                Meta m = meta(d, b);
                if (m != null) meta = m;
                if (t != null && (best == null || (long) t.header().width() * t.header().height() > (long) best.header().width() * best.header().height())) best = t;
            }
        }
        if (ifd0 == null || best == null) throw new IOException("The file is damaged.");
        Crx.Header h = best.header();
        if (!h.readable()) throw new IOException(Makers.UNSUPPORTED);
        short[] values = Crx.decode(d, h, best.offset(), best.size());
        int w = h.width();
        int height = h.height();

        Folder note = maker == null ? new Folder() : maker.first();
        Folder colors = meta == null ? null : colors(d, meta);
        int[] crop = {0, 0, w, height};
        double[] black = Makers.same(0);
        Entry info = note.get(SENSOR_INFO);
        if (info != null && info.count() > 8) {
            int left = (int) info.whole(5);
            int top = (int) info.whole(6);
            crop = new int[]{left, top, (int) info.whole(7) - left + 1, (int) info.whole(8) - top + 1};
            black = Canon.darkBorder(values, w, height, left);
        }
        Camera c = Makers.camera(ifd0.first());
        double white = Makers.white(values, c.white() > 0 ? c.white() : (1 << h.bits()) - 1);
        int[] cfa = switch (h.cfa()) {
            case 1 -> new int[]{1, 0, 2, 1};
            case 2 -> new int[]{1, 2, 0, 1};
            case 3 -> new int[]{2, 1, 1, 0};
            default -> Makers.RGGB;
        };
        return new Shot(Sensor.of(w, height, 1, values, cfa, black, white, crop), Canon.balance(colors != null ? colors.get(COLORS) : note.get(COLORS)), c.matrix(), ifd0.first().whole(0x112, 1));
    }

    /** Die Spur, wenn sie Messwerte von CRX hat: trak/mdia/minf/stbl mit stsd (CRAW mit CMP1), stsz und co64. */
    private static Track track(byte[] d, Box trak) throws IOException {
        Box mdia = child(d, trak, "mdia");
        Box minf = mdia == null ? null : child(d, mdia, "minf");
        Box stbl = minf == null ? null : child(d, minf, "stbl");
        if (stbl == null) return null;
        Crx.Header header = null;
        long offset = -1;
        long size = -1;
        for (Box b : boxes(d, stbl.body(), stbl.end())) {
            switch (b.type()) {
                case "stsd" -> {
                    int cmp1 = find(d, b.body(), b.end(), "CMP1");
                    if (cmp1 >= 0 && cmp1 + 4 + 32 <= b.end()) header = Crx.Header.of(d, cmp1 + 4);
                }
                case "stsz" -> {
                    long fixed = Crx.s32(d, b.body() + 4) & 0xFFFFFFFFL;
                    size = fixed != 0 ? fixed : Crx.s32(d, b.body() + 12) & 0xFFFFFFFFL;
                }
                case "co64" -> offset = (Crx.s32(d, b.body() + 8) & 0xFFFFFFFFL) << 32 | Crx.s32(d, b.body() + 12) & 0xFFFFFFFFL;
                case "stco" -> offset = Crx.s32(d, b.body() + 8) & 0xFFFFFFFFL;
                default -> { }
            }
        }
        return header == null || offset < 0 || size <= 0 ? null : new Track(header, offset, size);
    }

    /** Die Spur, wenn ihr Inhalt CTMD ist. */
    private static Meta meta(byte[] d, Box trak) throws IOException {
        Box mdia = child(d, trak, "mdia");
        Box minf = mdia == null ? null : child(d, mdia, "minf");
        Box stbl = minf == null ? null : child(d, minf, "stbl");
        if (stbl == null) return null;
        boolean ctmd = false;
        long offset = -1;
        long size = -1;
        for (Box b : boxes(d, stbl.body(), stbl.end())) {
            switch (b.type()) {
                case "stsd" -> ctmd = find(d, b.body(), b.end(), "CTMD") >= 0;
                case "stsz" -> {
                    long fixed = Crx.s32(d, b.body() + 4) & 0xFFFFFFFFL;
                    size = fixed != 0 ? fixed : Crx.s32(d, b.body() + 12) & 0xFFFFFFFFL;
                }
                case "co64" -> offset = (Crx.s32(d, b.body() + 8) & 0xFFFFFFFFL) << 32 | Crx.s32(d, b.body() + 12) & 0xFFFFFFFFL;
                case "stco" -> offset = Crx.s32(d, b.body() + 8) & 0xFFFFFFFFL;
                default -> { }
            }
        }
        return ctmd && offset >= 0 && size > 0 && offset + size <= d.length ? new Meta(offset, size) : null;
    }

    /**
     * Die Makernote mit den Farbdaten aus der CTMD-Spur: Datensaetze aus Laenge (4 Byte) und Art (2 Byte), alles in
     * Little Endian; in den Arten 7 und 8 stehen ab Byte 12 Eintraege aus Laenge und Tag, und Tag 0x927c ist eine
     * Makernote als eigenes TIFF. null, wenn keine darin ist.
     */
    static Folder colors(byte[] d, Meta m) {
        long end = m.offset() + m.size();
        long at = m.offset();
        try {
            while (at + 6 < end) {
                long size = le32(d, at);
                int type = (d[(int) at + 4] & 0xFF) | (d[(int) at + 5] & 0xFF) << 8;
                if (size < 1 || at + size > end) return null;
                if (type == 7 || type == 8) {
                    for (long p = at + 12; p + 8 < at + size; ) {
                        long length = le32(d, p);
                        long tag = le32(d, p + 4);
                        if (length < 8 || p + length > at + size) return null;
                        if (tag == 0x927C) {
                            // nur das erste Verzeichnis: dahinter verweist die Kette ins Leere
                            byte[] note = Arrays.copyOfRange(d, (int) p + 8, (int) (p + length));
                            Tiff.Bytes bytes = new Tiff.Bytes(note, note[0] == 'I');
                            Folder first = Tiff.folder(bytes, bytes.u32(4), 0);
                            if (first.get(COLORS) != null) return first;
                        }
                        p += length;
                    }
                }
                at += size;
            }
        } catch (IOException | RuntimeException e) {
            return null; // dann eben ohne Weissabgleich der Kamera
        }
        return null;
    }

    private static long le32(byte[] d, long at) {
        int i = (int) at;
        return (d[i] & 0xFFL) | (d[i + 1] & 0xFFL) << 8 | (d[i + 2] & 0xFFL) << 16 | (d[i + 3] & 0xFFL) << 24;
    }

    private static int find(byte[] d, int from, int to, String type) {
        byte[] t = type.getBytes(StandardCharsets.ISO_8859_1);
        outer:
        for (int i = from; i + 4 <= to; i++) {
            for (int j = 0; j < 4; j++) if (d[i + j] != t[j]) continue outer;
            return i;
        }
        return -1;
    }
}
