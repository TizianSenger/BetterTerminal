package dev.gimbal.companion;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;

/** Haltung, Gesicht und Bewegungen der Figur. Das Gegenstück zu pose() und face() in web/src/bot.js. */
final class FigurePose {

    static final double TAU = Math.PI * 2;

    /** Was von außen in die Pose einfließt. */
    static final class Input {
        State state = State.IDLE;
        double t;                     // Sekunden im Zustand
        double lookX, lookY;          // Blickrichtung, -1 bis 1
        boolean hat, phones;
        boolean music;                // wippt im Takt, wenn sonst nichts los ist
        double level;                 // Lautstaerke der Musik, 0 bis 1
        double progress = Double.NaN; // Build-Fortschritt 0..1, NaN = unbekannt
        double spin;                  // Drehwinkel der Ringe beim Bauen
        double wheel = Double.NaN;    // Reifenwinkel beim Rollen, NaN = aus der Zeit
        int dir = 1;                  // Rollrichtung: 1 rechts, -1 links
        int pass, fail, total;
    }

    enum State {
        IDLE(4), BUILD(2), TEST(4), OK(2), ERROR(2), WAVE(2), COMMIT(2), PUSH(2), CONFLICT(2),
        SEARCH(4), DEBUG(2), ROLL(2), DIZZY(2), YAWN(4), SLEEP(4);
        final double loop;
        State(double loop) { this.loop = loop; }
    }

    enum Eyes { BLOCK, SMILE, SLEEP, X, PROMPT, WORRY, SPIRAL }
    enum Mouth { SMILE, OPEN, WAVE, O, YAWN, BAR }

    private static final int MINT = 0x7dffd2, AMBER = 0xffc24d;

    // Körper
    double y, hx, hy, hz, ix, oy, wz, jarBug, jarTurn, tick;
    double hat, phones, lens, wrench, stamp, jar;
    final double[][] hand = new double[2][];  // x, y, z, rotZ, rotX
    double[] note, parcel;
    int[] led = {0, 0, 0};
    int bulb = MINT;
    // Gesicht
    int color = MINT, back = 0x0d2a2a;
    Eyes eyes = Eyes.BLOCK;
    Mouth mouth = Mouth.SMILE;
    double open = 1, lx, ly, blush, o, bar, rightEye = 1;
    // Testring: Anzahl Segmente, -1 = normales Muster
    int segPass = -1, segFail;

    private static double s(double a) { return Math.sin(a); }
    private static double c(double a) { return Math.cos(a); }
    private static double mix(double a, double b, double k) { return a + (b - a) * k; }
    private static double clamp(double x) { return Math.max(0, Math.min(1, x)); }
    private static double ease(double x) { x = clamp(x); return x * x * (3 - 2 * x); }
    private static double blink(double t, double at) { double d = Math.abs(t - at); return d < .1 ? d / .1 : 1; }
    private static double[] v(double... a) { return a; }
    private void hands(double[] l, double[] r) { hand[0] = l; hand[1] = r; }
    private void chase(double phase) { for (int i = 0; i < 3; i++) led[i] = Math.floorMod((long) Math.floor(phase), 3) == i ? 1 : 0; }

    static FigurePose of(Input in) {
        FigurePose p = new FigurePose();
        double loop = in.state.loop, t = in.t % loop, u = t / loop, w = TAU * u;
        p.lx = in.lookX;
        p.ly = in.lookY;
        p.y = .05 * s(w);
        p.hx = in.lookY * .16;
        p.hy = in.lookX * .42;
        p.ix = -.42 + .1 * s(w);
        p.oy = .52 + .14 * c(w);
        p.wz = .12 * s(w);
        p.hands(v(-.6, -.8 + .03 * s(w + 1), .6, .35, 0), v(.6, -.8 + .03 * s(w + 2), .6, -.35, 0));
        p.hat = in.hat ? 1 : 0;
        p.phones = in.phones ? 1 : 0;
        p.note = v(0, -.72, 1, 0);
        p.parcel = v(0, -.62, 1, 0, 0);

        switch (in.state) {
            case IDLE -> {
                p.open = Math.min(blink(t, 1.3), Math.min(blink(t, 3.1), blink(t, 3.35)));
                p.hz = .035 * s(w);
                p.led = new int[]{1, 0, 0};
                if (in.music) {
                    double beat = Math.abs(s(4 * w));
                    p.y = .05 * beat * (.6 + in.level);
                    p.hx += .1 * beat;
                    p.hz = .11 * s(2 * w);
                    p.hy += .1 * s(w);
                    p.ix = -1.0 + .12 * s(2 * w); // Ringe flacher, damit man den Kopfhoerer sieht
                    p.oy = .2 + .2 * s(w);
                    p.eyes = Eyes.SMILE;
                    p.blush = .5;
                    p.chase(t * 4);
                } else if (in.phones) {
                    p.hx += .05 * s(4 * w);
                    p.hz = .05 * s(2 * w);
                    p.open = Math.min(p.open, .72);
                }
            }
            case BUILD -> {
                p.ix = in.spin;
                p.oy = in.spin + .6;
                p.wz = 0;
                p.hx = .06;
                p.hy = in.lookX * .2;
                p.y = .04 * s(2 * w);
                p.prompt(in, t);
                p.bar = Double.isNaN(in.progress) ? Math.floor(u * 9) / 8 : clamp(in.progress);
                p.hat = 0;
                p.wrench = 1;
                p.hand[0][1] += .07 * Math.abs(s(w * 3));
                p.hand[1] = v(.66, -.78 + .03 * s(4 * w), .62, -.1 + .28 * s(4 * w), .35);
            }
            case TEST -> {
                p.ix = -.1 + .03 * s(w);
                p.oy = .16 + .04 * c(w);
                p.wz = 0;
                p.hat = 0;
                p.hy = in.lookX * .2;
                p.prompt(in, t);
                int total = Math.max(1, in.total);
                p.bar = clamp((in.pass + in.fail) / (double) total);
                p.segPass = (int) Math.round(Math.min(1, in.pass / (double) total) * 48);
                p.segFail = Math.min(48 - p.segPass, Math.max(in.fail > 0 ? 1 : 0, (int) Math.round(in.fail / (double) total * 48)));
                if (in.fail > 0) { p.color = p.bulb = AMBER; p.back = 0x2c220c; }
            }
            case OK -> {
                double j = Math.abs(s(w));
                p.y = .2 * j;
                p.hz = .13 * s(w);
                p.hx = -.1;
                p.ix = -.5 + .16 * s(w);
                p.oy = .62 * s(w);
                p.eyes = Eyes.SMILE;
                p.mouth = Mouth.OPEN;
                p.blush = .95;
                p.led = new int[]{1, 1, 1};
                p.hands(v(-.9, -.42 + .16 * j, .82, .45 + .25 * s(2 * w), 0), v(.9, -.42 + .16 * j, .82, -.45 + .25 * s(2 * w), 0));
            }
            case ERROR -> {
                double j = s(w * 12) * .035;
                p.y = -.04;
                p.hz = j + .05;
                p.hx = .1;
                p.ix = -.3 + .16 * s(w * 6);
                p.oy = .5 + .16 * s(w * 8);
                p.color = p.bulb = 0xff6f61;
                p.back = 0x34100f;
                p.eyes = Eyes.X;
                p.mouth = Mouth.WAVE;
                p.lx = in.lookX * .3;
                p.ly = 0;
                if (t * 2 % 1 < .5) p.led = new int[]{2, 2, 2};
                p.hands(v(-.72, -.36 + .02 * s(w * 9), .82, -.3, 0), v(.72, -.36 + .02 * c(w * 9), .82, .3, 0));
            }
            case ROLL -> {
                int d = in.dir;
                p.ix = .05 * s(w * 2);
                p.oy = .34;
                p.wz = Double.isNaN(in.wheel) ? -w * d : in.wheel;
                p.y = .015 * s(4 * w);
                p.hy = .42 * d + in.lookX * .1;
                p.hz = -.07 * d + .02 * s(2 * w);
                p.lx = .55 * d;
                p.blush = .55;
                p.chase(t * 4);
                p.hands(v(-.62, -.78 + .06 * s(2 * w), .58 - .1 * s(2 * w), .3, 0), v(.66, -.76 - .06 * s(2 * w), .58 + .1 * s(2 * w), -.3, 0));
            }
            case SLEEP -> {
                double b = s(w);
                p.y = -.1 + .035 * b;
                p.hx = .24 + .03 * b;
                p.hy = 0;
                p.hz = .15;
                p.ix = -1.02 + .04 * b;
                p.oy = .2;
                p.eyes = Eyes.SLEEP;
                p.mouth = Mouth.O;
                p.o = b;
                p.lx = p.ly = 0;
                p.color = 0x63c9d8;
                p.back = 0x0a1b24;
                p.bulb = 0x2c6f78;
                p.hands(v(-.4, -.86 + .03 * b, .66, -.5, 0), v(.4, -.86 + .03 * b, .66, .5, 0));
            }
            case WAVE -> {
                p.hz = -.1 + .04 * s(2 * w);
                p.hx = -.04;
                p.y = .06 * Math.abs(s(w));
                p.mouth = Mouth.OPEN;
                p.blush = .8;
                p.open = blink(t, 1);
                p.led = new int[]{1, 1, 1};
                p.hand[1] = v(.98, -.12 + .04 * s(2 * w), .74, -.15 + .5 * s(3 * w), 0);
            }
            case COMMIT -> {
                double l = u < .3 ? ease(u / .3) : u < .42 ? 1 - ease((u - .3) / .12)
                        : u < .58 ? 0 : .75 * ease((u - .58) / .2) * (1 - ease((u - .82) / .18));
                double hit = u >= .42 && u < .5 ? 1 - (u - .42) / .08 : 0;
                p.stamp = 1;
                p.note = v(.06, -.7 - .05 * hit, .98, ease(u / .1) * (1 - ease((u - .9) / .1)));
                p.tick = u > .42 ? 1 : 0;
                p.hands(v(-.33, -.76 - .05 * hit, .92, -.2, 0), v(.2, -.36 + .42 * l, 1.06, .06 - .12 * l, .15));
                p.hx = .16 - .1 * l;
                p.y = -.05 * hit;
                p.lx = .15;
                p.ly = .8;
                p.open = hit > 0 ? .2 : 1;
                if (u > .55) { p.eyes = Eyes.SMILE; p.blush = .7; p.ly = .2; }
                p.led = u > .42 ? new int[]{1, 1, 1} : new int[]{1, 0, 0};
            }
            case PUSH -> {
                double k = clamp((u - .34) / .36), a = ease(u / .34) * (1 - ease((u - .34) / .06));
                double th = ease((u - .32) / .08) * (1 - ease((u - .72) / .25)), inn = u > .86 ? ease((u - .86) / .12) : u < .7 ? 1 : 0;
                p.parcel = u < .72
                        ? v(mix(0, 1.5, k) - .1 * a, mix(-.62, .95, k) + .45 * s(k * Math.PI) - .12 * a, mix(1, .5, k), inn * (1 - k * k), -k * 5)
                        : v(0, -.62, 1, inn, 0);
                p.hands(v(mix(-.3, -.15, th), -.68 - .12 * a + .4 * th, mix(.94, 1.02, th), -.5 + .3 * th, 0),
                        v(mix(.3, .78, th), -.68 - .12 * a + .62 * th, .94, .5 - 1.1 * th, 0));
                p.hy = .45 * th;
                p.hz = -.1 * th + .05 * a;
                p.hx = .1 * a - .12 * th;
                p.oy = .52 + .3 * th;
                p.lx = .8 * th;
                p.ly = .6 * (1 - th) - .5 * th;
                if (th > .5) { p.eyes = Eyes.SMILE; p.mouth = Mouth.OPEN; p.blush = .8; }
                p.led = new int[]{1, k > .2 ? 1 : 0, k > .6 ? 1 : 0};
            }
            case CONFLICT -> {
                double q = u * 3 % 1, j = Math.exp(-7 * q) * s(q * 34);
                p.ix = .5 + .16 * j;
                p.oy = -.72 - .22 * j;
                p.wz = .2 + .1 * j;
                p.hz = .07 + .05 * j;
                p.hx = .05;
                p.y = .02 * j;
                p.color = p.bulb = AMBER;
                p.back = 0x2c220c;
                p.eyes = Eyes.WORRY;
                p.mouth = Mouth.WAVE;
                p.lx = in.lookX * .3;
                p.ly = .1;
                p.led = q < .4 ? new int[]{2, 0, 2} : new int[]{0, 2, 0};
                p.hands(v(-.8, -.5 + .04 * j, .82, -.2 + .3 * j, 0), v(.8, -.5 - .04 * j, .82, .2 + .3 * j, 0));
            }
            case DIZZY -> {
                p.hz = .17 * s(w);
                p.hx = .1 * c(w);
                p.hy = .16 * c(w);
                p.ix = -.4 + .28 * s(w);
                p.oy = .4 * c(w);
                p.wz = .4 * s(w);
                p.y = .04 * s(2 * w);
                p.eyes = Eyes.SPIRAL;
                p.mouth = Mouth.WAVE;
                p.o = 2 * w;
                p.lx = p.ly = 0;
                p.color = p.bulb = 0xb7a4ff;
                p.back = 0x1c1633;
                p.chase(u * 6);
                p.hands(v(-.74, -.66 + .06 * c(w), .66, .8 + .3 * s(w), 0), v(.74, -.66 - .06 * c(w), .66, -.8 + .3 * s(w), 0));
            }
            case YAWN -> {
                double a = ease((u - .12) / .22) * (1 - ease((u - .62) / .16));
                p.hx = .08 - .24 * a;
                p.hz = .06 * a;
                p.ix = -.42 - .2 * a;
                p.y = .04 * s(w) + .05 * a;
                p.open = u < .8 ? .42 : Math.min(.55, blink(t, 3.6));
                p.lx = 0;
                p.ly = .2;
                if (a > .25) p.eyes = Eyes.SLEEP;
                p.mouth = a > .05 ? Mouth.YAWN : Mouth.O;
                p.o = a > .05 ? a : 0;
                p.hand[0] = v(mix(-.6, -.34, a), mix(-.8, -.4, a), mix(.6, 1.04, a), mix(.35, -.5, a), 0);
                p.led = new int[]{1, 0, 0};
            }
            case SEARCH -> {
                double q = s(w);
                p.lens = 1;
                p.hand[1] = v(.36 + .09 * q, -.42 + .03 * c(2 * w), 1.05, -.05 - .05 * q, 0);
                p.hy = .1 + .12 * q;
                p.hx = .05;
                p.hz = -.05;
                p.lx = .35 + .35 * q;
                p.ly = .05;
                p.rightEye = 1.3;
                p.open = blink(t, 2.2);
                p.chase(t * 3);
            }
            case DEBUG -> {
                p.jar = 1;
                p.jarBug = .1 * Math.abs(s(2 * w));
                p.jarTurn = .6 * s(w);
                p.hands(v(-.36, -.74 + .015 * s(w), .9, -.35, 0), v(.36, -.74 + .015 * s(w), .9, .35, 0));
                p.hx = .13;
                p.hy = .08 * s(w);
                p.lx = .35 * s(w);
                p.ly = .95;
                p.open = Math.min(.85, blink(t, 1.1));
                p.led = new int[]{1, 0, 1};
            }
        }
        return p;
    }

    private void prompt(Input in, double t) {
        eyes = Eyes.PROMPT;
        mouth = Mouth.BAR;
        lx = in.lookX * .2;
        ly = 0;
        open = t * 2 % 1 < .55 ? 1 : 0;
        chase(t * 6);
    }

    // ---------------------------------------------------------------- Gesicht

    /** Gleicher Wert heißt gleiches Bild: dann muss das Gesicht nicht neu gezeichnet werden. */
    long faceKey() {
        long k = 17;
        for (double d : new double[]{open * 20, lx * 24, ly * 24, blush * 10, mouth == Mouth.O || mouth == Mouth.YAWN || eyes == Eyes.SPIRAL ? o * 12 : 0, bar * 120, rightEye * 10})
            k = k * 1009 + Math.round(d);
        return ((k * 31 + color) * 31 + back) * 64 + eyes.ordinal() * 8L + mouth.ordinal();
    }

    /** Zeichnet das Gesicht auf den Bildschirm (Koordinaten wie in bot.js: 704 x 512). */
    void drawFace(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.scale(img.getWidth() / 704.0, img.getHeight() / 512.0);
        g.setPaint(new RadialGradientPaint(352, 256, 380, new float[]{0, 1}, new Color[]{new Color(back), new Color(0x04070a)}));
        g.fillRect(0, 0, 704, 512);
        g.translate(352 + lx * 40, 256 + ly * 28);
        g.scale(1.2, 1.2);
        g.translate(0, -6);

        for (int side = -1; side <= 1; side += 2) {
            double x = side * 128, y = -34;
            AffineTransform keep = g.getTransform();
            if (side > 0 && rightEye != 1) {
                g.translate(x, y);
                g.scale(rightEye, rightEye);
                g.translate(-x, -y);
            }
            Path2D q = new Path2D.Double();
            switch (eyes) {
                case BLOCK -> {
                    double h = Math.max(14, 142 * open), w = 78 + (1 - open) * 18, r = Math.min(26, h / 2) * 2;
                    glow(g, new RoundRectangle2D.Double(x - w / 2, y - h / 2, w, h, r, r), color);
                    if (open > .5) {
                        g.setColor(new Color(0xf4fffb));
                        g.fill(new RoundRectangle2D.Double(x - 22, y - h / 2 + 16, 22, 30 * open, 18, 18));
                    }
                }
                case SMILE -> { q.moveTo(x - 50, y + 26); q.quadTo(x, y - 62, x + 50, y + 26); glow(g, line(q, 26), color); }
                case SLEEP -> { q.moveTo(x - 46, y + 12); q.quadTo(x, y + 42, x + 46, y + 12); glow(g, line(q, 26), color); }
                case X -> {
                    q.moveTo(x + side * 38, y - 44); q.lineTo(x - side * 38, y); q.lineTo(x + side * 38, y + 44);
                    glow(g, line(q, 26), color);
                }
                case PROMPT -> {
                    if (side < 0) {
                        q.moveTo(x - 34, y - 52); q.lineTo(x + 34, y); q.lineTo(x - 34, y + 52);
                        glow(g, line(q, 26), color);
                    } else if (open > .5) {
                        glow(g, new RoundRectangle2D.Double(x - 52, y + 32, 104, 28, 20, 20), color);
                    }
                }
                case WORRY -> {
                    glow(g, new RoundRectangle2D.Double(x - 32, y - 34, 64, 92, 48, 48), color);
                    q.moveTo(x - side * 36, y - 74); q.lineTo(x + side * 36, y - 54);
                    glow(g, line(q, 17), color);
                }
                case SPIRAL -> {
                    for (int i = 0; i <= 46; i++) {
                        double a = i / 46.0 * TAU * 2.4 + o * side, r = 6 + i * 1.18;
                        if (i == 0) q.moveTo(x + c(a) * r, y + s(a) * r); else q.lineTo(x + c(a) * r, y + s(a) * r);
                    }
                    glow(g, line(q, 13), color);
                }
            }
            g.setTransform(keep);
        }

        Path2D q = new Path2D.Double();
        switch (mouth) {
            case SMILE -> { q.moveTo(-30, 66); q.quadTo(0, 96, 30, 66); glow(g, line(q, 15), color); }
            case OPEN -> {
                q.moveTo(-52, 58); q.lineTo(52, 58); q.quadTo(46, 124, 0, 124); q.quadTo(-46, 124, -52, 58); q.closePath();
                glow(g, q, color);
                tongue(g, 110, 24, 13);
            }
            case WAVE -> {
                q.moveTo(-54, 88);
                for (int i = 0; i <= 3; i++) q.lineTo(-54 + i * 36, i % 2 != 0 ? 72 : 96);
                glow(g, line(q, 15), color);
            }
            case O -> glow(g, oval(84, 11 + o * 5, 10 + o * 8), color);
            case YAWN -> { glow(g, oval(78, 16 + o * 26, 8 + o * 46), color); tongue(g, 78 + o * 28, o * 20, o * 13); }
            case BAR -> {
                glow(g, new BasicStroke(6).createStrokedShape(new RoundRectangle2D.Double(-120, 70, 240, 34, 24, 24)), color);
                double w = 220 * clamp(bar), r = Math.min(10, w);
                if (w > 3) { g.setColor(new Color(color)); g.fill(new RoundRectangle2D.Double(-110, 79, w, 16, r, r)); }
            }
        }
        if (blush > 0) {
            g.setColor(new Color(0xff, 0x8f, 0x86, (int) (255 * blush)));
            for (int side = -1; side <= 1; side += 2) g.fill(new Ellipse2D.Double(side * 216 - 30, 46, 60, 32));
        }
        g.dispose();
    }

    private static Shape oval(double cy, double rx, double ry) { return new Ellipse2D.Double(-rx, cy - ry, 2 * rx, 2 * ry); }

    private static Shape line(Shape s, float width) {
        return new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(s);
    }

    private static void tongue(Graphics2D g, double cy, double rx, double ry) {
        g.setColor(new Color(0xff7d6b));
        g.fill(oval(cy, rx, ry));
    }

    private static void glow(Graphics2D g, Shape s, int rgb) {
        Color c = new Color(rgb);
        for (int w = 44; w >= 12; w -= 16) {
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 26));
            g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(s);
        }
        g.setColor(c);
        g.fill(s);
    }
}
