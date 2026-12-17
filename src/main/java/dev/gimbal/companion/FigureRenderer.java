package dev.gimbal.companion;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.GZIPInputStream;

/**
 * Kleiner 3D-Renderer in reinem Java, zugeschnitten auf die Gimbal-Figur:
 * physikalisches Material, Umgebungslicht, Schatten, Kantenglättung, transparenter Hintergrund.
 * Nicht threadsicher: immer nur aus einem Thread gleichzeitig benutzen.
 */
final class FigureRenderer {

    // Reihenfolge der Knoten in figur.bin.gz
    private static final int ROOT = 0, HEAD = 1, INNER = 2, OUTER = 3, WHEEL = 4, HAND_L = 5, HAND_R = 6, ANTENNA = 7, HAT = 8,
            PHONES = 9, LENS = 10, WRENCH = 11, STAMP = 12, JAR = 13, BUG = 14, NOTE = 15, TICK = 16, PARCEL = 17, NODES = 18;
    private static final float CAM_Y = 1.05f, CAM_Z = 9.9f, ENV = .72f, EXPOSURE = 1.02f;

    private static final class Material {
        String name;
        float r, g, b, metal, rough, coat, coatRough, alpha;
        boolean unlit, screen;
        int env, coatEnv, seg = -1, led = -1;
        boolean shell, glow;
        float emit;
    }

    private static final class Part {
        int node, mat;
        boolean cast;
        float[] pos, nor, uv;
        int[] idx;
        float[] sx, sy, iz, nx, ny, nz;
    }

    private static Material[] sharedMats;
    private static Part[] sharedParts;
    private static int envN;
    private static float[] envRough;
    private static float[][] env;          // 0 = diffus, danach je Rauheit

    private final int size, ss, w;
    private final Material[] mats;
    private final Part[] parts;
    private final float[][] node = new float[NODES][12];
    private final float[] scale = new float[NODES];
    // G-Buffer
    private final float[] depth, gnx, gny, gnz, gu, gv;
    private final short[] gid;
    private final float[] glassDepth, glx, gly, glz;
    // Schatten
    private final int SM;
    private final float SMK;
    private final float[] shadow;
    private final float[] L = norm(-3, 5.5f, 5), R2 = norm(4, 2, -4), LR, LU;
    // Kamera
    private final float[] cf, cu;
    private final float focal;
    private final BufferedImage face;
    private final int[] facePx;
    private final float[] lin = new float[256];
    private final int[] toSrgb = new int[4097];
    private final float[] rgb = new float[3], tmp = new float[3], envOut = new float[3];
    private float shadowScale = 1;
    private int shell = 0xff5a26;
    private static final double YAW = -.16;
    private long faceKey = Long.MIN_VALUE;

    FigureRenderer(int size) {
        loadShared();
        this.size = size;
        ss = size <= 260 ? 3 : 2;
        w = size * ss;
        SM = size <= 180 ? 256 : 384;
        SMK = SM / 4.8f;
        shadow = new float[SM * SM];
        mats = new Material[sharedMats.length];
        for (int i = 0; i < mats.length; i++) mats[i] = copy(sharedMats[i]);
        parts = new Part[sharedParts.length];
        for (int i = 0; i < parts.length; i++) {
            Part s = sharedParts[i], p = new Part();
            p.node = s.node; p.mat = s.mat; p.cast = s.cast; p.pos = s.pos; p.nor = s.nor; p.uv = s.uv; p.idx = s.idx;
            int n = s.pos.length / 3;
            p.sx = new float[n]; p.sy = new float[n]; p.iz = new float[n];
            p.nx = new float[n]; p.ny = new float[n]; p.nz = new float[n];
            parts[i] = p;
        }
        int n = w * w;
        depth = new float[n]; gnx = new float[n]; gny = new float[n]; gnz = new float[n]; gu = new float[n]; gv = new float[n];
        gid = new short[n];
        glassDepth = new float[n]; glx = new float[n]; gly = new float[n]; glz = new float[n];
        cf = norm(0, -.03f - CAM_Y, -CAM_Z);
        cu = new float[]{0, -cf[2], cf[1]};
        focal = (float) (w / 2.0 / Math.tan(Math.toRadians(13)));
        LR = normalize(cross(new float[]{0, 1, 0}, L));
        LU = cross(L, LR);
        int fw = Math.max(96, Math.round(size * .56f));
        face = new BufferedImage(fw, fw * 512 / 704, BufferedImage.TYPE_INT_RGB);
        facePx = ((DataBufferInt) face.getRaster().getDataBuffer()).getData();
        for (int i = 0; i < 256; i++) lin[i] = srgbToLinear(i / 255f);
        for (int i = 0; i <= 4096; i++) {
            double x = i / 4096.0;
            toSrgb[i] = (int) Math.round(255 * (x <= .0031308 ? 12.92 * x : 1.055 * Math.pow(x, 1 / 2.4) - .055));
        }
    }

    int size() { return size; }
    void setShell(int rgb) { shell = rgb & 0xffffff; }

    // ---------------------------------------------------------------- Bild erzeugen

    BufferedImage render(Frame f) {
        place(f);
        long key = f.pose.faceKey();
        if (key != faceKey) { faceKey = key; f.pose.drawFace(face); }
        colorize(f.pose);
        Arrays.fill(depth, 0);
        Arrays.fill(gid, (short) -1);
        Arrays.fill(glassDepth, 0);
        Arrays.fill(shadow, -1e9f);
        for (int i = 0; i < parts.length; i++) {
            Part p = parts[i];
            if (scale[p.node] < .02f) continue;
            if (p.cast) shadowPass(p);
        }
        for (int i = 0; i < parts.length; i++) {
            Part p = parts[i];
            if (scale[p.node] < .02f) continue;
            project(p);
            raster(p, i, mats[p.mat].alpha < 1);
        }
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB_PRE);
        resolve(((DataBufferInt) out.getRaster().getDataBuffer()).getData());
        return out;
    }

    /** Geglättete Pose, fertig zum Zeichnen. Wird im Swing-Thread berechnet und danach nur noch gelesen. */
    static final class Frame {
        FigurePose pose;
        double[] v;   // y, Kopf xyz, Hand links(5), Hand rechts(5), Mütze, Kopfhörer, Lupe, Schlüssel, Stempel, Glas
        double[] a;   // Ringwinkel

        static Frame next(Frame last, FigurePose p, double dt) {
            Frame f = new Frame();
            f.pose = p;
            f.v = new double[20];
            double[] t = f.v;
            t[0] = p.y; t[1] = p.hx; t[2] = p.hy; t[3] = p.hz;
            System.arraycopy(p.hand[0], 0, t, 4, 5);
            System.arraycopy(p.hand[1], 0, t, 9, 5);
            t[14] = p.hat; t[15] = p.phones; t[16] = p.lens; t[17] = p.wrench; t[18] = p.stamp; t[19] = p.jar;
            f.a = new double[]{p.ix, p.oy, p.wz};
            if (last != null && dt > 0) {
                double k = 1 - Math.exp(-dt * 9), kh = 1 - Math.exp(-dt * 16);
                for (int i = 0; i < t.length; i++) t[i] = last.v[i] + (t[i] - last.v[i]) * (i > 3 ? kh : k);
                for (int i = 0; i < 3; i++) f.a[i] = last.a[i] + Math.IEEEremainder(f.a[i] - last.a[i], FigurePose.TAU) * k;
            }
            return f;
        }
    }

    private void place(Frame f) {
        double[] v = f.v;
        FigurePose p = f.pose;
        shadowScale = (float) Math.max(.5, 1 - v[0] * 1.6);
        set(ROOT, -1, 0, v[0], 0, 0, YAW, 0, 1);
        set(HEAD, ROOT, 0, 0, 0, v[1], v[2], v[3], 1.1);
        set(INNER, ROOT, 0, 0, 0, f.a[0], 0, 0, 1);
        set(OUTER, INNER, 0, 0, 0, 0, f.a[1], 0, 1);
        set(WHEEL, OUTER, 0, 0, 0, 0, 0, f.a[2], 1);
        set(HAND_L, ROOT, v[4], v[5], v[6], v[8], 0, v[7], 1);
        set(HAND_R, ROOT, v[9], v[10], v[11], v[13], 0, v[12], 1);
        set(ANTENNA, HEAD, 0, 0, 0, 0, 0, 0, 1 - v[14]);
        set(HAT, HEAD, 0, 0, 0, 0, 0, 0, v[14]);
        set(PHONES, HEAD, 0, .03, .42, 0, 0, 0, v[15] * 1.16); // groesser und weiter vorn, sonst verdecken ihn die Ringe
        set(LENS, HAND_R, 0, 0, 0, 0, 0, 0, v[16]);
        set(WRENCH, HAND_R, 0, 0, 0, 0, 0, 0, v[17]);
        set(STAMP, HAND_R, 0, 0, 0, 0, 0, 0, v[18]);
        set(JAR, ROOT, 0, -.62, 1, 0, 0, 0, v[19]);
        set(BUG, JAR, 0, p.jarBug + .03, 0, 0, p.jarTurn, 0, 1.45);
        set(NOTE, ROOT, p.note[0], p.note[1], p.note[2], -.5, 0, 0, p.note[3]);
        set(TICK, NOTE, 0, 0, 0, 0, 0, 0, p.tick);
        set(PARCEL, ROOT, p.parcel[0], p.parcel[1], p.parcel[2], .12, .35 + p.parcel[4] * .5, p.parcel[4], p.parcel[3]);
    }

    private void set(int n, int parent, double x, double y, double z, double rx, double ry, double rz, double s) {
        double a = Math.cos(rx), b = Math.sin(rx), c = Math.cos(ry), d = Math.sin(ry), e = Math.cos(rz), f = Math.sin(rz);
        s = Math.max(0, s);
        float[] m = {
                (float) (c * e * s), (float) (-c * f * s), (float) (d * s), (float) x,
                (float) ((a * f + b * d * e) * s), (float) ((a * e - b * d * f) * s), (float) (-b * c * s), (float) y,
                (float) ((b * f - a * d * e) * s), (float) ((b * e + a * d * f) * s), (float) (a * c * s), (float) z};
        scale[n] = (float) s * (parent < 0 ? 1 : scale[parent]);
        if (parent < 0) { System.arraycopy(m, 0, node[n], 0, 12); return; }
        float[] q = node[parent], o = node[n];
        for (int r = 0; r < 3; r++) {
            for (int k = 0; k < 4; k++) {
                o[r * 4 + k] = q[r * 4] * m[k] + q[r * 4 + 1] * m[4 + k] + q[r * 4 + 2] * m[8 + k] + (k == 3 ? q[r * 4 + 3] : 0);
            }
        }
    }

    private void colorize(FigurePose p) {
        for (Material m : mats) {
            if (m.shell) color(m, shell);
            if (m.glow) color(m, p.bulb);
            if (m.led >= 0) color(m, new int[]{0x3a2a24, 0x8dffd6, 0xff3b30}[p.led[m.led]]);
            if (m.seg >= 0) {
                if (p.segPass >= 0) {
                    boolean on = m.seg < p.segPass + p.segFail;
                    color(m, m.seg < p.segPass ? 0x22d67a : on ? 0xff3b30 : 0x34383f);
                    m.emit = on ? .55f : 0;
                } else {
                    double tau = FigurePose.TAU, a = (Math.PI / 2 - (m.seg + .5) / 48 * tau - .35) % tau;
                    if (a < 0) a += tau;
                    int k = (int) (a / (tau / 4));
                    color(m, a % (tau / 4) < .62 ? (k % 2 != 0 ? 0x1fb8a0 : shell) : 0xfff1dc);
                    m.emit = 0;
                }
            }
        }
    }

    private void color(Material m, int c) { m.r = lin[c >> 16 & 255]; m.g = lin[c >> 8 & 255]; m.b = lin[c & 255]; }

    // ---------------------------------------------------------------- Rastern

    private void project(Part p) {
        float[] m = node[p.node], a = p.pos, n = p.nor;
        float h = w / 2f;
        for (int i = 0, j = 0; i < p.sx.length; i++, j += 3) {
            float x = a[j], y = a[j + 1], z = a[j + 2];
            float wx = m[0] * x + m[1] * y + m[2] * z + m[3], wy = m[4] * x + m[5] * y + m[6] * z + m[7] - CAM_Y, wz = m[8] * x + m[9] * y + m[10] * z + m[11] - CAM_Z;
            float inv = 1 / (wy * cf[1] + wz * cf[2]);
            p.iz[i] = inv;
            p.sx[i] = h + wx * focal * inv;
            p.sy[i] = h - (wy * cu[1] + wz * cu[2]) * focal * inv;
            x = n[j]; y = n[j + 1]; z = n[j + 2];
            p.nx[i] = m[0] * x + m[1] * y + m[2] * z;
            p.ny[i] = m[4] * x + m[5] * y + m[6] * z;
            p.nz[i] = m[8] * x + m[9] * y + m[10] * z;
        }
    }

    private int spanFrom, spanTo;

    /** Welche Pixel 0..n einer Zeile im Dreieck liegen (alle drei Gewichte nicht negativ). */
    private boolean span(float a, float da, float b, float db, float c, float dc, int n) {
        float lo = 0, hi = n;
        if (da > 0) lo = Math.max(lo, -a / da); else if (da < 0) hi = Math.min(hi, -a / da); else if (a < 0) return false;
        if (db > 0) lo = Math.max(lo, -b / db); else if (db < 0) hi = Math.min(hi, -b / db); else if (b < 0) return false;
        if (dc > 0) lo = Math.max(lo, -c / dc); else if (dc < 0) hi = Math.min(hi, -c / dc); else if (c < 0) return false;
        spanFrom = (int) Math.ceil(lo - 1e-3f);
        spanTo = (int) Math.floor(hi + 1e-3f);
        return spanFrom <= spanTo;
    }

    private void raster(Part p, int id, boolean glass) {
        float[] sx = p.sx, sy = p.sy, iz = p.iz, uv = p.uv;
        int[] ix = p.idx;
        float[] db = glass ? glassDepth : depth, bx = glass ? glx : gnx, by = glass ? gly : gny, bz = glass ? glz : gnz;
        for (int t = 0; t < ix.length; t += 3) {
            int a = ix[t], b = ix[t + 1], c = ix[t + 2];
            float ax = sx[a], ay = sy[a], bxx = sx[b], byy = sy[b], cx = sx[c], cy = sy[c];
            float area = (bxx - ax) * (cy - ay) - (byy - ay) * (cx - ax);
            if (area >= -1e-6f) continue; // Rückseite (Bildschirm-y zeigt nach unten)
            int x0 = Math.max(0, (int) Math.ceil(Math.min(ax, Math.min(bxx, cx)) - .5f)), x1 = Math.min(w - 1, (int) Math.floor(Math.max(ax, Math.max(bxx, cx)) - .5f));
            int y0 = Math.max(0, (int) Math.ceil(Math.min(ay, Math.min(byy, cy)) - .5f)), y1 = Math.min(w - 1, (int) Math.floor(Math.max(ay, Math.max(byy, cy)) - .5f));
            if (x0 > x1 || y0 > y1) continue;
            float inv = 1 / area;
            float dbx = (cy - ay) * inv, dcx = -(byy - ay) * inv, dby = -(cx - ax) * inv, dcy = (bxx - ax) * inv;
            for (int y = y0; y <= y1; y++) {
                float px = x0 + .5f - ax, py = y + .5f - ay;
                float wb = px * dbx + py * dby, wc = px * dcx + py * dcy;
                if (!span(1 - wb - wc, -dbx - dcx, wb, dbx, wc, dcx, x1 - x0)) continue;
                int from = x0 + spanFrom, to = x0 + spanTo, o = y * w + from;
                wb += dbx * spanFrom; wc += dcx * spanFrom;
                for (int x = from; x <= to; x++, o++, wb += dbx, wc += dcx) {
                    float wa = 1 - wb - wc;
                    float z = wa * iz[a] + wb * iz[b] + wc * iz[c];
                    if (z <= db[o]) continue;
                    db[o] = z;
                    bx[o] = wa * p.nx[a] + wb * p.nx[b] + wc * p.nx[c];
                    by[o] = wa * p.ny[a] + wb * p.ny[b] + wc * p.ny[c];
                    bz[o] = wa * p.nz[a] + wb * p.nz[b] + wc * p.nz[c];
                    if (!glass) gid[o] = (short) id;
                    if (uv != null) {
                        gu[o] = wa * uv[a * 2] + wb * uv[b * 2] + wc * uv[c * 2];
                        gv[o] = wa * uv[a * 2 + 1] + wb * uv[b * 2 + 1] + wc * uv[c * 2 + 1];
                    }
                }
            }
        }
    }

    private void shadowPass(Part p) {
        float[] m = node[p.node], a = p.pos, sx = p.sx, sy = p.sy, d = p.iz;
        for (int i = 0, j = 0; i < sx.length; i++, j += 3) {
            float x = a[j], y = a[j + 1], z = a[j + 2];
            float wx = m[0] * x + m[1] * y + m[2] * z + m[3], wy = m[4] * x + m[5] * y + m[6] * z + m[7], wz = m[8] * x + m[9] * y + m[10] * z + m[11];
            sx[i] = (wx * LR[0] + wy * LR[1] + wz * LR[2] + 2.4f) * SMK;
            sy[i] = (wx * LU[0] + wy * LU[1] + wz * LU[2] + 2.4f) * SMK;
            d[i] = wx * L[0] + wy * L[1] + wz * L[2];
        }
        int[] ix = p.idx;
        for (int t = 0; t < ix.length; t += 3) {
            int i = ix[t], j = ix[t + 1], k = ix[t + 2];
            float ax = sx[i], ay = sy[i], bx = sx[j], by = sy[j], cx = sx[k], cy = sy[k];
            float area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax);
            if (area <= 1e-6f) continue;
            int x0 = Math.max(0, (int) Math.ceil(Math.min(ax, Math.min(bx, cx)) - .5f)), x1 = Math.min(SM - 1, (int) Math.floor(Math.max(ax, Math.max(bx, cx)) - .5f));
            int y0 = Math.max(0, (int) Math.ceil(Math.min(ay, Math.min(by, cy)) - .5f)), y1 = Math.min(SM - 1, (int) Math.floor(Math.max(ay, Math.max(by, cy)) - .5f));
            if (x0 > x1 || y0 > y1) continue;
            float inv = 1 / area, dbx = (cy - ay) * inv, dcx = -(by - ay) * inv, px = x0 + .5f - ax;
            float dzx = dbx * (d[j] - d[i]) + dcx * (d[k] - d[i]);
            for (int y = y0; y <= y1; y++) {
                float py = y + .5f - ay, wb = px * dbx - py * (cx - ax) * inv, wc = px * dcx + py * (bx - ax) * inv;
                if (!span(1 - wb - wc, -dbx - dcx, wb, dbx, wc, dcx, x1 - x0)) continue;
                float z = d[i] + wb * (d[j] - d[i]) + wc * (d[k] - d[i]) + dzx * spanFrom;
                for (int o = y * SM + x0 + spanFrom, e = y * SM + x0 + spanTo; o <= e; o++, z += dzx) {
                    if (z > shadow[o]) shadow[o] = z;
                }
            }
        }
    }

    private float lit(float x, float y, float z, float nx, float ny, float nz) {
        x += nx * .03f; y += ny * .03f; z += nz * .03f;
        float u = (x * LR[0] + y * LR[1] + z * LR[2] + 2.4f) * SMK - .5f, v = (x * LU[0] + y * LU[1] + z * LU[2] + 2.4f) * SMK - .5f;
        float d = x * L[0] + y * L[1] + z * L[2] + .012f;
        int iu = (int) u, iv = (int) v;
        if (iu < 2 || iv < 2 || iu > SM - 4 || iv > SM - 4) return 1;
        float fu = u - iu, fv = v - iv, sum = 0;
        for (int j = -1; j <= 2; j++) {
            float wy = j == -1 ? 1 - fv : j == 2 ? fv : 1;
            for (int i = -1; i <= 2; i++) {
                if (d >= shadow[(iv + j) * SM + iu + i]) sum += wy * (i == -1 ? 1 - fu : i == 2 ? fu : 1);
            }
        }
        return sum / 9;
    }

    // ---------------------------------------------------------------- Beleuchten

    private void resolve(int[] out) {
        int n2 = ss * ss;
        int[] ids = new int[n2], cnt = new int[n2];
        float[] ax = new float[n2], ay = new float[n2], az = new float[n2], ad = new float[n2], au = new float[n2], av = new float[n2];
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int k = 0, gc = 0;
                float gx = 0, gy = 0, gz = 0, gd = 0;
                for (int j = 0; j < ss; j++) {
                    int o = (y * ss + j) * w + x * ss;
                    for (int i = 0; i < ss; i++, o++) {
                        if (glassDepth[o] > depth[o]) { gc++; gx += glx[o]; gy += gly[o]; gz += glz[o]; gd += glassDepth[o]; }
                        int id = gid[o];
                        if (id < 0) continue;
                        int s = 0;
                        while (s < k && ids[s] != id) s++;
                        if (s == k) { ids[k++] = id; cnt[s] = 0; ax[s] = ay[s] = az[s] = ad[s] = au[s] = av[s] = 0; }
                        cnt[s]++;
                        ax[s] += gnx[o]; ay[s] += gny[o]; az[s] += gnz[o]; ad[s] += depth[o]; au[s] += gu[o]; av[s] += gv[o];
                    }
                }
                float r = 0, g = 0, b = 0, cov = 0;
                for (int s = 0; s < k; s++) {
                    shade(mats[parts[ids[s]].mat], x, y, ax[s], ay[s], az[s], ad[s] / cnt[s], au[s] / cnt[s], av[s] / cnt[s]);
                    float c = cnt[s] / (float) n2;
                    cov += c;
                    r += srgb(rgb[0]) * c; g += srgb(rgb[1]) * c; b += srgb(rgb[2]) * c;
                }
                float al = cov;
                if (cov < 1) al += (1 - cov) * ground(x, y);
                if (gc > 0) {
                    float c = gc / (float) n2;
                    glassShade(x, y, gx, gy, gz, gd / gc);
                    float a = .16f * c;
                    r = r * (1 - a) + srgb(rgb[0]) * c; g = g * (1 - a) + srgb(rgb[1]) * c; b = b * (1 - a) + srgb(rgb[2]) * c;
                    al = Math.max(Math.min(1, al + (1 - al) * a), Math.max(r, Math.max(g, b)) / 255f);
                }
                if (al <= .002f) continue;
                int A = Math.min(255, Math.round(al * 255));
                out[y * size + x] = A << 24 | Math.min(A, Math.round(r)) << 16 | Math.min(A, Math.round(g)) << 8 | Math.min(A, Math.round(b));
            }
        }
    }

    private int srgb(float v) { return toSrgb[v <= 0 ? 0 : v >= 1 ? 4096 : (int) (v * 4096 + .5f)]; }

    /** Weicher Bodenschatten: Deckkraft am Pixel. */
    private float ground(int x, int y) {
        float px = ((x + .5f) * ss - w / 2f) / focal, py = (w / 2f - (y + .5f) * ss) / focal;
        float dy = cf[1] + cu[1] * py, dz = cf[2] + cu[2] * py;
        if (dy >= -1e-4f) return 0;
        float t = (-1.98f - CAM_Y) / dy, gx = px * t / (1.5f * shadowScale), gz = (CAM_Z + dz * t) / (.65f * shadowScale);
        float r = (float) Math.sqrt(gx * gx + gz * gz);
        return r >= 1 ? 0 : r < .5f ? .5f - .6f * r : .4f * (1 - r);
    }

    private float vx, vy, vz, px, py, pz;

    private void eye(int x, int y, float iz) {
        float rx = ((x + .5f) * ss - w / 2f) / focal, ry = (w / 2f - (y + .5f) * ss) / focal, z = 1 / iz;
        vx = rx; vy = cf[1] + cu[1] * ry; vz = cf[2] + cu[2] * ry;
        px = vx * z; py = CAM_Y + vy * z; pz = CAM_Z + vz * z;
        float l = -1 / (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
        vx *= l; vy *= l; vz *= l;
    }

    private void shade(Material m, int x, int y, float nx, float ny, float nz, float iz, float u, float v) {
        if (m.unlit) { tone(m.r, m.g, m.b); return; }
        float l = 1 / (float) Math.sqrt(nx * nx + ny * ny + nz * nz + 1e-12f);
        nx *= l; ny *= l; nz *= l;
        eye(x, y, iz);
        float nv = Math.max(.001f, nx * vx + ny * vy + nz * vz);
        float rx = 2 * nv * nx - vx, ry = 2 * nv * ny - vy, rz = 2 * nv * nz - vz;
        float nl = nx * L[0] + ny * L[1] + nz * L[2], n2 = nx * R2[0] + ny * R2[1] + nz * R2[2];
        float sh = nl > 0 ? lit(px, py, pz, nx, ny, nz) : 0;
        float kl = nl > 0 ? nl * 2.1f * sh : 0, k2 = n2 > 0 ? n2 * 1.2f : 0;
        float lr = kl, lg = kl * .871f, lb = kl * .723f, r2 = k2 * .275f, g2 = k2 * .815f, b2 = k2;

        float f0r = .04f + (m.r - .04f) * m.metal, f0g = .04f + (m.g - .04f) * m.metal, f0b = .04f + (m.b - .04f) * m.metal;
        float dif = 1 - m.metal, ip = (float) (1 / Math.PI), es = m.screen ? .55f / .72f : 1;
        sample(0, nx, ny, nz);
        float r = m.r * dif * (envOut[0] * ENV * es + (lr + r2) * ip), g = m.g * dif * (envOut[1] * ENV * es + (lg + g2) * ip), b = m.b * dif * (envOut[2] * ENV * es + (lb + b2) * ip);
        dfg(m.rough, nv);
        sample(m.env, rx, ry, rz);
        float A = dfgA, B = dfgB;
        r += envOut[0] * ENV * es * (f0r * A + B);
        g += envOut[1] * ENV * es * (f0g * A + B);
        b += envOut[2] * ENV * es * (f0b * A + B);
        if (kl > 0) {
            float s = ggx(m.rough, nx, ny, nz, nv, nl, L), f = fres;
            r += s * lr * (f0r + (1 - f0r) * f); g += s * lg * (f0g + (1 - f0g) * f); b += s * lb * (f0b + (1 - f0b) * f);
        }
        if (k2 > 0) {
            float s = ggx(m.rough, nx, ny, nz, nv, n2, R2), f = fres;
            r += s * r2 * (f0r + (1 - f0r) * f); g += s * g2 * (f0g + (1 - f0g) * f); b += s * b2 * (f0b + (1 - f0b) * f);
        }
        if (m.screen) {
            faceColor(u, v);
            r += tmp[0] * 1.15f; g += tmp[1] * 1.15f; b += tmp[2] * 1.15f;
        }
        if (m.emit > 0) { r += m.r * m.emit; g += m.g * m.emit; b += m.b * m.emit; }
        if (m.coat > 0) {
            float q = 1 - nv, fc = m.coat * (.04f + .96f * q * q * q * q * q);
            r *= 1 - fc; g *= 1 - fc; b *= 1 - fc;
            dfg(m.coatRough, nv);
            float c = (.04f * dfgA + dfgB) * ENV * es * m.coat;
            sample(m.coatEnv, rx, ry, rz);
            r += envOut[0] * c; g += envOut[1] * c; b += envOut[2] * c;
            if (kl > 0) {
                float s = ggx(m.coatRough, nx, ny, nz, nv, nl, L) * (.04f + .96f * fres) * m.coat;
                r += s * lr; g += s * lg; b += s * lb;
            }
        }
        tone(r, g, b);
    }

    private void glassShade(int x, int y, float nx, float ny, float nz, float iz) {
        float l = 1 / (float) Math.sqrt(nx * nx + ny * ny + nz * nz + 1e-12f);
        nx *= l; ny *= l; nz *= l;
        eye(x, y, iz);
        float nv = Math.max(.001f, nx * vx + ny * vy + nz * vz);
        sample(1, 2 * nv * nx - vx, 2 * nv * ny - vy, 2 * nv * nz - vz);
        float q = 1 - nv, f = (.05f + .95f * q * q * q * q * q) * ENV;
        tone(envOut[0] * f + .05f, envOut[1] * f + .07f, envOut[2] * f + .07f);
    }

    private float dfgA, dfgB, fres;

    private void dfg(float rough, float nv) {
        float rx = 1 - rough, ry = -.0275f * rough + .0425f, rz = -.572f * rough + 1.04f, rw = .022f * rough - .04f;
        float a = Math.min(rx * rx, (float) Math.exp(-6.43 * nv)) * rx + ry;
        dfgA = -1.04f * a + rz;
        dfgB = 1.04f * a + rw;
    }

    /** GGX ohne Fresnel, der Fresnel-Faktor landet in {@link #fres}. */
    private float ggx(float rough, float nx, float ny, float nz, float nv, float nl, float[] d) {
        float hx = vx + d[0], hy = vy + d[1], hz = vz + d[2], l = 1 / (float) Math.sqrt(hx * hx + hy * hy + hz * hz + 1e-9f);
        float nh = (nx * hx + ny * hy + nz * hz) * l, vh = (vx * hx + vy * hy + vz * hz) * l;
        float q = 1 - vh;
        fres = q * q * q * q * q;
        rough = Math.max(rough, .07f);
        float a = rough * rough, a2 = a * a, e = nh * nh * (a2 - 1) + 1;
        float vis = .5f / (nl * (float) Math.sqrt(nv * nv * (1 - a2) + a2) + nv * (float) Math.sqrt(nl * nl * (1 - a2) + a2) + 1e-6f);
        return a2 / ((float) Math.PI * e * e) * vis;
    }

    /** Umgebungslicht aus einer Oktaeder-Karte, bilinear. */
    private void sample(int map, float x, float y, float z) {
        float s = 1 / (Math.abs(x) + Math.abs(y) + Math.abs(z)), u = x * s, v = y * s;
        if (z < 0) {
            float a = (1 - Math.abs(v)) * (u >= 0 ? 1 : -1);
            v = (1 - Math.abs(u)) * (v >= 0 ? 1 : -1);
            u = a;
        }
        int n = envN;
        float fx = Math.max(0, Math.min(n - 1.001f, (u * .5f + .5f) * n - .5f)), fy = Math.max(0, Math.min(n - 1.001f, (v * .5f + .5f) * n - .5f));
        int ix = (int) fx, iy = (int) fy, o = (iy * n + ix) * 3;
        fx -= ix; fy -= iy;
        float[] e = env[map];
        float a = (1 - fx) * (1 - fy), b = fx * (1 - fy), c = (1 - fx) * fy, d = fx * fy;
        int q = o + n * 3;
        envOut[0] = e[o] * a + e[o + 3] * b + e[q] * c + e[q + 3] * d;
        envOut[1] = e[o + 1] * a + e[o + 4] * b + e[q + 1] * c + e[q + 4] * d;
        envOut[2] = e[o + 2] * a + e[o + 5] * b + e[q + 2] * c + e[q + 5] * d;
    }

    private void faceColor(float u, float v) {
        int fw = face.getWidth(), fh = face.getHeight();
        float x = Math.max(0, Math.min(fw - 1.001f, u * fw - .5f)), y = Math.max(0, Math.min(fh - 1.001f, (1 - v) * fh - .5f));
        int ix = (int) x, iy = (int) y, o = iy * fw + ix;
        x -= ix; y -= iy;
        int p = facePx[o], q = facePx[o + 1], r = facePx[o + fw], s = facePx[o + fw + 1];
        float a = (1 - x) * (1 - y), b = x * (1 - y), c = (1 - x) * y, d = x * y;
        for (int i = 0, k = 16; i < 3; i++, k -= 8) tmp[i] = lin[p >> k & 255] * a + lin[q >> k & 255] * b + lin[r >> k & 255] * c + lin[s >> k & 255] * d;
    }

    /** Khronos PBR Neutral: hält die Farben satt. */
    private void tone(float r, float g, float b) {
        r *= EXPOSURE; g *= EXPOSURE; b *= EXPOSURE;
        float x = Math.min(r, Math.min(g, b)), off = x < .08f ? x - 6.25f * x * x : .04f;
        r -= off; g -= off; b -= off;
        float peak = Math.max(r, Math.max(g, b));
        if (peak >= .76f) {
            float d = .24f, np = 1 - d * d / (peak + d - .76f), k = np / peak;
            float t = 1 - 1 / (.15f * (peak - np) + 1);
            r = r * k * (1 - t) + np * t; g = g * k * (1 - t) + np * t; b = b * k * (1 - t) + np * t;
        }
        rgb[0] = r; rgb[1] = g; rgb[2] = b;
    }

    // ---------------------------------------------------------------- Daten laden

    private static synchronized void loadShared() {
        if (sharedParts != null) return;
        try (DataInputStream in = open("licht.bin.gz")) {
            envN = in.readInt();
            envRough = new float[in.readInt()];
            for (int i = 0; i < envRough.length; i++) envRough[i] = in.readFloat();
            env = new float[envRough.length + 1][envN * envN * 3];
            for (float[] e : env) for (int i = 0; i < e.length; i++) { float s = in.readUnsignedShort() / 65535f; e[i] = s * s * 8; }
        } catch (IOException e) { throw new UncheckedIOException(e); }
        try (DataInputStream in = open("figur.bin.gz")) {
            Material[] ms = new Material[in.readInt()];
            for (int i = 0; i < ms.length; i++) {
                Material m = ms[i] = new Material();
                m.name = new String(in.readNBytes(12), StandardCharsets.US_ASCII).trim();
                m.r = in.readFloat(); m.g = in.readFloat(); m.b = in.readFloat(); m.metal = in.readFloat(); m.rough = in.readFloat();
                m.coat = in.readFloat(); m.coatRough = in.readFloat(); m.alpha = in.readFloat(); m.unlit = in.readInt() == 1;
                m.env = nearest(m.rough); m.coatEnv = nearest(m.coatRough);
                m.screen = m.name.equals("screen"); m.shell = m.name.equals("shell"); m.glow = m.name.equals("glow");
                if (m.name.startsWith("seg")) m.seg = Integer.parseInt(m.name.substring(3));
                if (m.name.startsWith("led")) m.led = Integer.parseInt(m.name.substring(3));
            }
            Part[] ps = new Part[in.readInt()];
            for (int i = 0; i < ps.length; i++) {
                Part p = ps[i] = new Part();
                p.node = in.readInt(); p.mat = in.readInt(); p.cast = in.readInt() == 1;
                int n = in.readInt(); boolean uv = in.readInt() == 1;
                p.idx = new int[in.readInt()];
                p.pos = new float[n * 3]; p.nor = new float[n * 3];
                for (int k = 0; k < n * 3; k++) p.pos[k] = in.readFloat();
                for (int k = 0; k < n * 3; k++) p.nor[k] = in.readShort() / 32767f;
                if (uv) { p.uv = new float[n * 2]; for (int k = 0; k < n * 2; k++) p.uv[k] = in.readFloat(); }
                for (int k = 0; k < p.idx.length; k++) p.idx[k] = in.readInt();
            }
            sharedMats = ms;
            sharedParts = ps;
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private static DataInputStream open(String name) throws IOException {
        InputStream in = FigureRenderer.class.getResourceAsStream("/dev/gimbal/companion/" + name);
        if (in == null) throw new FileNotFoundException("Fehlt im Classpath: gimbal/companion/daten/" + name);
        return new DataInputStream(new BufferedInputStream(new GZIPInputStream(in), 1 << 16));
    }

    private static int nearest(float rough) {
        int best = 0;
        for (int i = 1; i < envRough.length; i++) if (Math.abs(envRough[i] - rough) < Math.abs(envRough[best] - rough)) best = i;
        return best + 1;
    }

    private static Material copy(Material s) {
        Material m = new Material();
        m.name = s.name; m.r = s.r; m.g = s.g; m.b = s.b; m.metal = s.metal; m.rough = s.rough; m.coat = s.coat; m.coatRough = s.coatRough;
        m.alpha = s.alpha; m.unlit = s.unlit; m.screen = s.screen; m.env = s.env; m.coatEnv = s.coatEnv; m.seg = s.seg; m.led = s.led; m.shell = s.shell; m.glow = s.glow;
        return m;
    }

    private static float srgbToLinear(float c) { return c <= .04045f ? c / 12.92f : (float) Math.pow((c + .055) / 1.055, 2.4); }
    private static float[] norm(float x, float y, float z) { return normalize(new float[]{x, y, z}); }
    private static float[] normalize(float[] v) {
        float l = (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return new float[]{v[0] / l, v[1] / l, v[2] / l};
    }
    private static float[] cross(float[] a, float[] b) {
        return new float[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }
}
