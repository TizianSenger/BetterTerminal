package dev.gimbal.media;

import dev.gimbal.media.CutList.Piece;
import dev.gimbal.media.Ffmpeg.Info;
import dev.gimbal.media.Gpu.Powers;
import dev.gimbal.media.Grade.Param;
import dev.gimbal.media.ImageFiles.Format;
import dev.gimbal.media.ImageOps.Box;
import dev.gimbal.media.VideoEdit.Audio;
import dev.gimbal.media.VideoEdit.Boost;
import dev.gimbal.media.VideoEdit.Fade;
import dev.gimbal.media.VideoEdit.Music;
import dev.gimbal.media.VideoEdit.State;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Ein fertiger FFmpeg-Aufruf samt den kleinen Dateien, die er braucht: Farbtabelle, Vignette, Titel. Ausgefuehrt wird er
 * von {@link MediaFiles#run}.
 *
 * @param files Name im Arbeitsordner und Inhalt; der entsteht erst beim Ausfuehren
 */
record VideoPlan(List<String> arguments, Map<String, Content> files) {
    @FunctionalInterface
    interface Content {
        byte[] bytes() throws IOException;
    }

    /**
     * Wie das Ergebnis aussehen soll.
     *
     * @param megabytes hoechstens so gross; 0 = in guter Qualitaet
     * @param side      hoechstens so viele Bildpunkte auf der kuerzeren Seite, bei GIF in der Breite; 0 = wie das Original
     * @param exact     genau schneiden, auch wenn dafuer neu kodiert werden muss
     */
    record Output(MediaFormat format, double megabytes, int side, boolean exact) {
        static final Output STANDARD = new Output(MediaFormat.MP4, 0, 0, false);

        private boolean untouched() {
            return megabytes == 0 && side == 0;
        }
    }

    /** Eine Groesse in Bildpunkten. */
    record Size(int width, int height) {}

    private static final int SOUND_RATE = 48_000;
    private static final long MIN_BITS = 100_000;
    /** So lange klingt Musik am Ende aus, in Sekunden. */
    private static final double MUSIC_FADE = 2;
    private static final int HD = 720;
    private static final int MOST_PIECES = 6;
    private static final double MOST_FPS = 480;
    /** Breiter koennen die Karten H.264 nicht schreiben. */
    private static final int MOST_ENCODED = 4096;
    /** Bilder je Sekunde beim Ein- und Ausblenden von Titeln. */
    private static final double FADE_FPS = 60;
    /** Von HDR in normale Farben, sonst sehen Aufnahmen neuerer Handys grau und flau aus. */
    private static final String FROM_HDR = "zscale=t=linear:npl=100,format=gbrpf32le,zscale=p=bt709,tonemap=hable:desat=0,"
            + "zscale=t=bt709:m=bt709:r=tv,format=yuv420p";

    // ---------------------------------------------------------------- Aufrufe

    /** Schnelles Kuerzen: vorhandene Bilder kopieren statt neu zu kodieren. Schneidet nur an Schluesselbildern. */
    static boolean fast(Info info, State s, Output out) {
        return out.format().video() && !out.exact() && out.untouched() && s.onlyTrimmed() && s.paces().isEmpty() && out.format().keepsPicture(info.codec())
                && (s.audio().muted() || out.format().keepsSound(info.sounds()));
    }

    /** Ohne Grafikkarte; laeuft ueberall gleich. */
    static VideoPlan export(Info info, State s, Output out, Path source, Path target) {
        return export(info, s, out, source, target, Powers.NONE);
    }

    static VideoPlan export(Info info, State s, Output out, Path source, Path target, Powers powers) {
        if (fast(info, s, out)) return trim(info, s, out, source, target);
        MediaFormat format = out.format();
        boolean picture = !format.soundOnly();
        boolean tone = format != MediaFormat.GIF && (info.sound() && !s.audio().muted() || s.audio().music() != null || format.soundOnly());
        Size size = size(info, s, out);
        Smoother smoother = Smoother.of(info, s, powers);
        // Zwischen zwei Schnitten darf nichts ineinanderfliessen; bei sehr vielen Stuecken wuerde das aber zu teuer
        boolean each = smoother != null && s.cuts().pieces().size() <= MOST_PIECES && !info.hdr();
        boolean enlarge = size.width() > natural(info, s).width();
        int card = smoother != null && smoother.device() >= 0 ? smoother.device() : enlarge ? powers.enlarge() : -1;
        Graph g = new Graph(source, card >= 0 ? Powers.use(card).toArray(String[]::new) : new String[0]);
        // "Stumm" gilt fuers Video; wer nur den Ton speichert, will ihn auch hoeren
        g.join(s.segments(), picture, tone && info.sound() && (!s.audio().muted() || format.soundOnly() && s.audio().music() == null), each ? "," + smoother.filter() : "");
        List<String> end = new ArrayList<>();
        if (picture) {
            if (smoother != null && !each) g.picture((info.hdr() ? FROM_HDR + "," : "") + smoother.filter());
            if (Double.compare(s.speed(), 1) != 0) g.picture("setpts=PTS/" + number(s.speed()));
            String enlarging = enlarge && powers.enlarge() >= 0 ? Gpu.enlarging(size.width(), size.height())
                    : "scale=" + size.width() + ":" + size.height() + ":flags=lanczos" + (enlarge ? ",format=yuv420p,cas=0.5" : "");
            draw(g, smoother != null && !each ? info.normal() : info, s, size, s.steady(), enlarging);
            insets(g, s, size);
            titles(g, s, size);
            fade(g, s);
            if (format == MediaFormat.GIF) {
                // Eigene Farbtabelle, sonst werden aus Farbverlaeufen Streifen
                g.picture("fps=12");
                g.picture("split[p][q];[p]palettegen=stats_mode=diff[t];[q][t]paletteuse=dither=bayer:bayer_scale=4");
            } else {
                end.addAll(format.pictureCodec(bits(info, s, out, tone), Math.max(size.width(), size.height()) <= MOST_ENCODED ? powers.encoder() : ""));
                end.addAll(List.of("-colorspace", matrix(info), "-color_primaries", matrix(info), "-color_trc", matrix(info)));
            }
        }
        if (tone) {
            sound(g, s);
            end.addAll(format.soundCodec());
        }
        end.addAll(format.container());
        end.add(target.toString());
        return g.plan(picture, tone, end);
    }

    private static VideoPlan trim(Info info, State s, Output out, Path source, Path target) {
        Piece p = s.cuts().pieces().get(0);
        List<String> a = new ArrayList<>(List.of("-ss", time(p.from()), "-i", source.toString(), "-t", time(p.length()), "-map", "0:v:0"));
        if (info.sound() && !s.audio().muted()) a.addAll(List.of("-map", "0:a:0"));
        a.addAll(List.of("-c", "copy"));
        a.addAll(tag(info, out.format()));
        a.addAll(out.format().container());
        a.add(target.toString());
        return plain(a);
    }

    /** Ein anderes Format. Was hineinpasst, wird unveraendert uebernommen; das geht schnell und ohne Verlust. */
    static VideoPlan convert(Info info, Style style, Output out, Path source, Path target) {
        return convert(info, style, Boost.NONE, out, source, target, Powers.NONE);
    }

    static VideoPlan convert(Info info, Style style, Boost boost, Output out, Path source, Path target, Powers powers) {
        MediaFormat format = out.format();
        State whole = State.of(CutList.whole(info.millis())).with(style).with(boost);
        if (format.soundOnly()) {
            List<String> a = new ArrayList<>(List.of("-i", source.toString(), "-map", "0:a:0"));
            a.addAll(format.keepsSound(info.sounds()) ? List.of("-c:a", "copy") : format.soundCodec());
            a.addAll(format.container());
            a.add(target.toString());
            return plain(a);
        }
        if (format == MediaFormat.GIF || !out.untouched() || !style.none() || !boost.equals(Boost.NONE)) return export(info, whole, out, source, target, powers);
        List<String> a = new ArrayList<>(List.of("-i", source.toString(), "-map", "0:v:0", "-map", "0:a?"));
        if (format.keepsPicture(info.codec())) {
            a.addAll(List.of("-c:v", "copy"));
            a.addAll(tag(info, format));
        } else {
            a.addAll(List.of("-vf", (info.hdr() ? FROM_HDR + "," : "") + "scale=trunc(iw/2)*2:trunc(ih/2)*2"));
            a.addAll(format.pictureCodec(bits(info, whole, out, info.sound()), Math.max(info.width(), info.height()) <= MOST_ENCODED ? powers.encoder() : ""));
        }
        a.addAll(format.keepsSound(info.sounds()) ? List.of("-c:a", "copy") : format.soundCodec());
        a.addAll(format.container());
        a.add(target.toString());
        return plain(a);
    }

    /** True, wenn {@link #convert} Bild und Ton nur umpackt. */
    static boolean onlyRepacks(Info info, Style style, Output out) {
        if (out.format().soundOnly()) return out.format().keepsSound(info.sounds());
        return style.none() && out.untouched() && out.format().keepsPicture(info.codec()) && out.format().keepsSound(info.sounds());
    }

    /** Apple-Geraete erkennen HEVC nur mit dieser Kennung. */
    private static List<String> tag(Info info, MediaFormat format) {
        return "hevc".equals(info.codec()) && (format == MediaFormat.MP4 || format == MediaFormat.MOV) ? List.of("-tag:v", "hvc1") : List.of();
    }

    /** Ein einzelnes Bild, so wie es im fertigen Video aussieht. @param position im Schnitt */
    static VideoPlan still(Info info, State s, long position, Path source, Path target) {
        long last = Math.max(0, Math.round(info.seconds() * 1000 - 1000 / info.fps()));
        long at = Math.min(s.cuts().source(position), last);
        Graph g = new Graph(source, "-ss", time(at));
        g.pictureAt("0:v:0");
        Size size = size(info, s, Output.STANDARD);
        draw(g, info, s, size, false, "scale=" + size.width() + ":" + size.height() + ":flags=lanczos");
        for (Title t : s.titles()) if (t.shows(at)) g.layer(() -> png(t.layer(size.width(), size.height())), "");
        return g.plan(true, false, List.of("-frames:v", "1", "-f", "image2", "-update", "1", "-c:v", "png", target.toString()));
    }

    /** Eine kleine Kopie, die JavaFX abspielen kann. */
    static VideoPlan preview(Info info, Path source, Path target) {
        List<String> a = new ArrayList<>(List.of("-i", source.toString()));
        if (info.video()) {
            a.addAll(List.of("-map", "0:v:0", "-map", "0:a:0?", "-vf", (info.hdr() ? FROM_HDR + "," : "") + "scale='min(1280,iw)':-2,scale=trunc(iw/2)*2:trunc(ih/2)*2",
                    "-c:v", "libopenh264", "-b:v", "2500k", "-g", "30", "-pix_fmt", "yuv420p", "-c:a", "aac", "-ac", "2", "-f", "mp4", target.toString()));
        } else {
            a.addAll(List.of("-map", "0:a:0", "-c:a", "pcm_s16le", "-f", "wav", target.toString()));
        }
        return plain(a);
    }

    /** Vorschaubilder nebeneinander in einem Bild. */
    static VideoPlan strip(Info info, int count, int height, Path source, Path target) {
        double every = Math.max(0.04, info.seconds() / count);
        return plain(List.of("-i", source.toString(), "-an", "-vf", "fps=1/" + number(every) + ",scale=-2:" + height + ",tile=" + count + "x1",
                "-frames:v", "1", "-f", "image2", "-update", "1", "-c:v", "png", target.toString()));
    }

    /**
     * Mehrere Videos hintereinander. Alle werden auf die Groesse des ersten gebracht, mit schwarzem Rand, wo es nicht
     * passt; ohne Ton ist es dort still.
     */
    static VideoPlan join(List<Info> infos, List<Path> sources, Output out, Path target) {
        return join(infos, sources, out, target, 0);
    }

    /**
     * Wie oben, mit einem Uebergang zwischen den Clips: Bild und Ton blenden so viele Sekunden ineinander. Laenger als die
     * Haelfte des kuerzesten Clips wird er nicht, sonst ueberlappten sich zwei Uebergaenge.
     *
     * @param blend Sekunden; 0 = harter Schnitt
     */
    static VideoPlan join(List<Info> infos, List<Path> sources, Output out, Path target, double blend) {
        Info first = infos.get(0);
        Size size = size(first, State.of(CutList.whole(1)), out);
        List<String> a = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        StringBuilder all = new StringBuilder();
        double seconds = 0;
        for (int i = 0; i < infos.size(); i++) {
            Info info = infos.get(i);
            seconds += info.seconds();
            a.addAll(List.of("-i", sources.get(i).toString()));
            f.append('[').append(i).append(":v:0]").append(info.hdr() ? FROM_HDR + "," : "")
                    .append("scale=").append(size.width()).append(':').append(size.height()).append(":force_original_aspect_ratio=decrease,pad=")
                    .append(size.width()).append(':').append(size.height()).append(":-1:-1,setsar=1,fps=").append(number(Math.min(60, first.fps())))
                    .append(",format=yuv420p[v").append(i).append("];");
            f.append(info.sound() ? "[" + i + ":a:0]" : "anullsrc=r=" + SOUND_RATE + ":cl=stereo,")
                    .append("aresample=").append(SOUND_RATE).append(",aformat=channel_layouts=stereo,apad,atrim=duration=").append(number(info.seconds()))
                    .append("[a").append(i).append("];");
            all.append("[v").append(i).append("][a").append(i).append(']');
        }
        double shortest = infos.stream().mapToDouble(Info::seconds).min().orElse(0);
        double d = Math.min(blend, shortest / 2);
        if (infos.size() < 2 || d < 0.04) {
            f.append(all).append("concat=n=").append(infos.size()).append(":v=1:a=1[v][a]");
        } else {
            // Je Uebergang ein xfade fuer das Bild und ein acrossfade fuer den Ton; der Film wird um ihre Laenge kuerzer
            String v = "v0";
            String s = "a0";
            double at = infos.get(0).seconds();
            for (int i = 1; i < infos.size(); i++) {
                String nv = i == infos.size() - 1 ? "v" : "x" + i;
                String ns = i == infos.size() - 1 ? "a" : "y" + i;
                f.append('[').append(v).append("][v").append(i).append("]xfade=transition=fade:duration=").append(number(d))
                        .append(":offset=").append(number(at - d)).append('[').append(nv).append("];");
                f.append('[').append(s).append("][a").append(i).append("]acrossfade=d=").append(number(d)).append('[').append(ns).append(']')
                        .append(i == infos.size() - 1 ? "" : ";");
                at += infos.get(i).seconds() - d;
                v = nv;
                s = ns;
            }
            seconds = at;
        }
        a.addAll(List.of("-filter_complex", f.toString(), "-map", "[v]", "-map", "[a]"));
        a.addAll(out.format().pictureCodec(bits(size, first.fps(), seconds, out, true)));
        a.addAll(out.format().soundCodec());
        a.addAll(out.format().container());
        a.add(target.toString());
        return plain(a);
    }

    private static VideoPlan plain(List<String> arguments) {
        return new VideoPlan(List.copyOf(arguments), Map.of());
    }

    // ---------------------------------------------------------------- Bild

    /** Zwischenbilder aus der Bewegung. @param device Karte, -1 = der Prozessor rechnet */
    private record Smoother(String filter, int device) {
        /** null = es sind schon genug Bilder da */
        static Smoother of(Info info, State s, Powers powers) {
            // Danach wird das Video noch schneller oder langsamer; in Zeitlupe braucht es entsprechend mehr
            double fps = Math.min(MOST_FPS, s.boost().fps() / s.speed());
            if (s.boost().fps() <= 0 || fps <= info.fps() * 1.05) return null;
            if (powers.smooth() >= 0) return new Smoother(Gpu.smoothing(fps), powers.smooth());
            return new Smoother("minterpolate=fps=" + number(fps) + ":mi_mode=mci:mc_mode=aobmc:me_mode=bidir:vsbmc=1", -1);
        }
    }

    /** So gross ist der sichtbare Teil des Videos von sich aus. */
    private static Size natural(Info info, State s) {
        int w = s.crop() == null ? info.width() : s.crop().width();
        int h = s.crop() == null ? info.height() : s.crop().height();
        return s.turns() % 2 == 0 ? new Size(w, h) : new Size(h, w);
    }

    /** So gross wird das Ergebnis. Beide Seiten sind gerade, das verlangt H.264. */
    static Size size(Info info, State s, Output out) {
        Size natural = natural(info, s);
        // Mehr als viermal so gross lohnt sich nie
        double larger = Math.max(1, Math.min(4, s.boost().side() / (double) Math.min(natural.width(), natural.height())));
        double w = natural.width() * larger;
        double h = natural.height() * larger;
        double measured = out.format() == MediaFormat.GIF ? w : Math.min(w, h);
        double factor = out.side() > 0 ? Math.min(1, out.side() / measured) : 1;
        return new Size(even(w * factor), even(h * factor));
    }

    private static int even(double v) {
        return Math.max(2, (int) Math.floor(v / 2 + 1e-6) * 2);
    }

    /** Alles, was sich am Bild aendert, in derselben Reihenfolge wie {@link Develop#apply}. */
    private static void draw(Graph g, Info info, State s, Size size, boolean steady, String scale) {
        if (info.hdr()) g.picture(FROM_HDR);
        if (steady) g.picture("deshake=rx=32:ry=32:edge=mirror");
        Box c = s.crop();
        if (c != null) g.picture("crop=" + c.width() + ":" + c.height() + ":" + c.x() + ":" + c.y());
        switch (s.turns()) {
            case 1 -> g.picture("transpose=clock");
            case 2 -> g.picture("hflip,vflip");
            case 3 -> g.picture("transpose=cclock");
            default -> { }
        }
        g.picture(scale + ",setsar=1");
        Grade grade = s.style().grade();
        if (s.style().none()) return;
        if (grade.get(Param.DENOISE) > 0) g.picture("format=yuv420p,fftdnoiz=sigma=" + number(2 + 14 * grade.get(Param.DENOISE)));
        if (grade.changesColors()) {
            g.files.put("look.cube", () -> new Lut(grade).cube().getBytes(StandardCharsets.US_ASCII));
            g.picture("scale=in_color_matrix=" + matrix(info) + ",format=gbrp,lut3d=file=look.cube:interp=tetrahedral,scale=out_color_matrix="
                    + matrix(info) + ":out_range=tv");
        }
        g.picture("format=yuv420p");
        if (grade.get(Param.CLARITY) != 0) {
            g.picture("split[c1][c2];[c2]gblur=sigma=" + number(Develop.claritySigma(size.width(), size.height())) + "[c3];[c1][c3]lut2=c0='clip(x+(x-y)*"
                    + number(grade.get(Param.CLARITY) * Develop.CLARITY) + ",0,255)':c1=x:c2=x");
        }
        if (grade.get(Param.SHARPNESS) > 0) g.picture("unsharp=5:5:" + number(grade.get(Param.SHARPNESS) * Develop.SHARPNESS) + ":5:5:0");
        areasAndGlow(g, info, s.style(), size);
        double vignette = grade.get(Param.VIGNETTE);
        if (vignette != 0) g.layer(() -> png(Develop.vignetteLayer(size.width(), size.height(), vignette)), "");
        if (grade.get(Param.GRAIN) > 0) g.picture("noise=c0s=" + Math.round(grade.get(Param.GRAIN) * Develop.GRAIN) + ":c0f=t");
    }

    /** Bereiche und Leuchten rechnen in Rot, Gruen und Blau, damit die Maske fuer alle Kanaele gleich gilt. */
    private static void areasAndGlow(Graph g, Info info, Style style, Size size) {
        List<Area> areas = style.areas().stream().filter(a -> !a.grade().none()).toList();
        double glow = style.grade().get(Param.GLOW);
        if (areas.isEmpty() && glow == 0) return;
        g.picture("scale=in_color_matrix=" + matrix(info) + ",format=gbrp");
        for (Area area : areas) {
            List<String> f = new ArrayList<>();
            Grade grade = area.grade();
            if (grade.changesColors()) {
                String name = "area" + g.files.size() + ".cube";
                g.files.put(name, () -> new Lut(grade).cube().getBytes(StandardCharsets.US_ASCII));
                f.add("lut3d=file=" + name + ":interp=tetrahedral");
            }
            if (grade.get(Param.CLARITY) != 0) {
                String all = "'clip(x+(x-y)*" + number(grade.get(Param.CLARITY) * Develop.CLARITY) + ",0,255)'";
                f.add("split[a1][a2];[a2]gblur=sigma=" + number(Develop.claritySigma(size.width(), size.height())) + "[a3];[a1][a3]lut2=c0=" + all + ":c1=" + all + ":c2=" + all);
            }
            double blur = area.blurSigma(size.width(), size.height());
            if (blur >= 0.5) f.add("gblur=sigma=" + number(blur) + ":steps=2");
            if (!f.isEmpty()) g.masked(String.join(",", f), () -> png(area.mask(size.width(), size.height())));
        }
        if (glow > 0) {
            String all = "'255-(255-x)*(255-y*y/255*" + number(glow * Develop.GLOW) + ")/255'";
            g.picture("split[g1][g2];[g2]gblur=sigma=" + number(Develop.glowSigma(size.width(), size.height())) + ":steps=2[g3];[g1][g3]lut2=c0=" + all + ":c1=" + all + ":c2=" + all);
        }
        g.picture("scale=out_color_matrix=" + matrix(info) + ":out_range=tv,format=yuv420p");
    }

    private static byte[] png(java.awt.image.BufferedImage image) throws IOException {
        return ImageFiles.encode(image, Format.PNG, 1);
    }

    /** Bild im Bild: jedes zweite Video verkleinert in seiner Ecke, nur waehrend seiner Zeit; danach bleibt der Film allein. */
    private static void insets(Graph g, State s, Size size) {
        for (VideoEdit.Inset i : s.insets()) {
            double from = s.outSeconds(s.cuts().position(i.from()));
            double to = s.outSeconds(s.cuts().position(i.to()));
            if (to <= from) continue;
            int w = Math.max(2, (int) Math.round(size.width() * i.width() / 2) * 2);
            int m = Math.max(2, (int) Math.round(size.width() * 0.03 / 2) * 2);
            String x = i.corner() % 2 == 0 ? String.valueOf(m) : "W-w-" + m;
            String y = i.corner() < 2 ? String.valueOf(m) : "H-h-" + m;
            g.video(i.file(), "scale=" + w + ":-2,setsar=1,format=yuv420p,trim=duration=" + number(to - from) + ",setpts=PTS-STARTPTS+" + number(from) + "/TB",
                    "x=" + x + ":y=" + y, ":eof_action=pass:enable='gte(t," + number(from) + ")*lt(t," + number(to) + ")'");
        }
    }

    private static void titles(Graph g, State s, Size size) {
        for (Title t : s.titles()) {
            double from = s.outSeconds(s.cuts().position(t.from()));
            double to = s.outSeconds(s.cuts().position(t.to()));
            // Ist die ganze Stelle herausgeschnitten, faellt der Titel mit weg
            if (to <= from) continue;
            String when = ":enable='gte(t," + number(from) + ")*lt(t," + number(to) + ")'";
            Content picture = () -> png(t.layer(size.width(), size.height()));
            if (t.motion() == Title.Motion.NONE) {
                g.layer(picture, when);
                continue;
            }
            // Dieselbe Bewegung wie in Title.pose
            double moving = Title.moving(to - from);
            String away = "pow(1-clip((t-" + number(from) + ")/" + number(moving) + ",0,1),3)";
            g.layer(picture, "loop=loop=-1:size=1,fps=" + number(FADE_FPS) + ",trim=duration=" + number(to - from) + ",format=rgba,fade=t=in:st=0:d=" + number(moving)
                    + ":alpha=1,fade=t=out:st=" + number(to - from - moving) + ":d=" + number(moving) + ":alpha=1,setpts=PTS+" + number(from) + "/TB",
                    "x='W*" + number(t.motion().left()) + "*" + away + "':y='H*" + number(t.motion().below()) + "*" + away + "'", when);
        }
    }

    private static void fade(Graph g, State s) {
        Fade f = s.fade();
        if (f.in() > 0) g.picture("fade=t=in:st=0:d=" + number(f.in()));
        if (f.out() > 0) g.picture("fade=t=out:st=" + number(Math.max(0, s.seconds() - f.out())) + ":d=" + number(f.out()));
    }

    /** Womit Helligkeit und Farbe des Videos gespeichert sind; falsch geraten verschieben sich alle Farben. */
    private static String matrix(Info info) {
        return info.hdr() || info.colors().isEmpty() && Math.min(info.width(), info.height()) >= HD || "bt709".equals(info.colors()) ? "bt709" : "smpte170m";
    }

    static long bits(Info info, State s, Output out, boolean tone) {
        Size size = size(info, s, out);
        Size natural = natural(info, s);
        // Vergroessert steckt nicht mehr im Bild als vorher, die Datei muss also nicht im selben Mass wachsen
        double extra = Math.max(1, (double) size.width() * size.height() / ((double) natural.width() * natural.height()));
        return Math.round(bits(size, Math.max(info.fps(), s.boost().fps()), s.seconds(), out, tone) / (out.megabytes() > 0 ? 1 : Math.sqrt(extra)));
    }

    private static long bits(Size size, double fps, double seconds, Output out, boolean tone) {
        long good = out.format().goodBits((double) size.width() * size.height(), fps);
        if (out.megabytes() <= 0) return good;
        // Etwas Luft fuer den Rahmen der Datei; groesser als in guter Qualitaet muss sie nie werden
        double total = out.megabytes() * 8_000_000 * 0.93 / Math.max(0.1, seconds);
        return Math.max(MIN_BITS, Math.min(good, Math.round(total - (tone ? MediaFormat.SOUND_BITS : 0))));
    }

    // ---------------------------------------------------------------- Ton

    /** Ton schneller oder langsamer, ohne die Tonhoehe zu aendern; langsamer als halb geht nur in mehreren Schritten. */
    static String tempo(double factor) {
        StringBuilder chain = new StringBuilder();
        double rest = factor;
        for (; rest < 0.5; rest *= 2) chain.append("atempo=0.5,");
        return chain.append("atempo=").append(number(rest)).toString();
    }

    private static void sound(Graph g, State s) {
        Audio audio = s.audio();
        Music music = audio.music();
        double seconds = s.seconds();
        if (g.hasSound()) {
            g.sound("aresample=" + SOUND_RATE);
            audio.effects().filters(SOUND_RATE).forEach(g::sound);
            g.sound("volume=" + number(audio.decibels()) + "dB");
            g.sound(tempo(s.speed()));
        }
        if (music != null) g.music(music, seconds);
        Fade f = s.fade();
        if (f.in() > 0) g.sound("afade=t=in:st=0:d=" + number(f.in()));
        if (f.out() > 0) g.sound("afade=t=out:st=" + number(Math.max(0, seconds - f.out())) + ":d=" + number(f.out()));
    }

    // ---------------------------------------------------------------- Der Aufbau eines Filters

    /** Setzt den Filter Stueck fuer Stueck zusammen: eine Kette fuer das Bild, eine fuer den Ton. */
    private static final class Graph {
        private final List<String> inputs = new ArrayList<>();
        private final Map<String, Content> files = new LinkedHashMap<>();
        private final StringBuilder text = new StringBuilder();
        private final List<String> pictures = new ArrayList<>();
        private final List<String> sounds = new ArrayList<>();
        private String pictureAt;
        private String soundAt;
        private int inputCount = 1;
        private int labels;

        Graph(Path source, String... before) {
            inputs.addAll(List.of(before));
            inputs.addAll(List.of("-i", source.toString()));
        }

        /** Jedes Stueck einzeln ausschneiden und aneinanderhaengen. @param each noch ein Filter je Stueck Bild, mit Komma davor */
        void join(List<VideoEdit.Segment> pieces, boolean picture, boolean tone, String each) {
            if (!picture && !tone) return;
            StringBuilder joined = new StringBuilder();
            for (int i = 0; i < pieces.size(); i++) {
                String range = "start=" + time(pieces.get(i).from()) + ":end=" + time(pieces.get(i).to());
                double f = pieces.get(i).factor();
                boolean paced = Double.compare(f, 1) != 0;
                if (picture) {
                    text.append("[0:v:0]trim=").append(range).append(paced ? ",setpts=(PTS-STARTPTS)/" + number(f) : ",setpts=PTS-STARTPTS").append(each).append("[v").append(i).append("];");
                    joined.append("[v").append(i).append(']');
                }
                if (tone) {
                    text.append("[0:a:0]atrim=").append(range).append(",asetpts=PTS-STARTPTS").append(paced ? "," + tempo(f) : "").append("[a").append(i).append("];");
                    joined.append("[a").append(i).append(']');
                }
            }
            text.append(joined).append("concat=n=").append(pieces.size()).append(":v=").append(picture ? 1 : 0).append(":a=").append(tone ? 1 : 0)
                    .append(picture ? "[cv]" : "").append(tone ? "[ca]" : "").append(';');
            pictureAt = picture ? "cv" : null;
            soundAt = tone ? "ca" : null;
        }

        void pictureAt(String label) {
            pictureAt = label;
        }

        boolean hasSound() {
            return soundAt != null;
        }

        void picture(String filter) {
            pictures.add(filter);
        }

        void sound(String filter) {
            sounds.add(filter);
        }

        private String next() {
            return "x" + labels++;
        }

        private void flushPicture(String to) {
            text.append('[').append(pictureAt).append(']').append(pictures.isEmpty() ? "null" : String.join(",", pictures)).append('[').append(to).append("];");
            pictures.clear();
            pictureAt = to;
        }

        private void flushSound(String to) {
            text.append('[').append(soundAt).append(']').append(sounds.isEmpty() ? "anull" : String.join(",", sounds)).append('[').append(to).append("];");
            sounds.clear();
            soundAt = to;
        }

        /** Legt ein durchsichtiges Bild derselben Groesse darueber. */
        void layer(Content png, String options) {
            layer(png, "null", "x=0:y=0", options);
        }

        /** @param filter bewegt oder blendet das Bild selbst. @param place wo es liegt, als Ausdruck ueber die Zeit */
        void layer(Content png, String filter, String place, String options) {
            int input = file(png);
            flushPicture(next());
            String own = next();
            String to = next();
            text.append('[').append(input).append(":v]").append(filter).append('[').append(own).append("];[").append(pictureAt).append("][").append(own)
                    .append("]overlay=").append(place).append(options).append('[').append(to).append("];");
            pictureAt = to;
        }

        /** Ein zweites Video ueber dem Bild, wie {@link #layer}. */
        void video(Path file, String filter, String place, String options) {
            inputs.addAll(List.of("-i", file.toString()));
            int input = inputCount++;
            flushPicture(next());
            String own = next();
            String to = next();
            text.append('[').append(input).append(":v:0]").append(filter).append('[').append(own).append("];[").append(pictureAt).append("][").append(own)
                    .append("]overlay=").append(place).append(options).append('[').append(to).append("];");
            pictureAt = to;
        }

        private int file(Content png) {
            String name = "layer" + inputCount + ".png";
            files.put(name, png);
            inputs.addAll(List.of("-i", name));
            return inputCount++;
        }

        /** Wendet einen Filter nur dort an, wo die Maske hell ist. */
        void masked(String filter, Content mask) {
            int input = file(mask);
            flushPicture(next());
            String plain = next();
            String other = next();
            String changed = next();
            String white = next();
            String to = next();
            text.append('[').append(pictureAt).append("]split[").append(plain).append("][").append(other).append("];[").append(other).append(']').append(filter).append('[')
                    .append(changed).append("];[").append(input).append(":v]format=gbrp[").append(white).append("];[").append(plain).append("][").append(changed).append("][")
                    .append(white).append("]maskedmerge[").append(to).append("];");
            pictureAt = to;
        }

        void music(Music music, double seconds) {
            inputs.addAll(List.of("-stream_loop", "-1", "-i", music.file().toString()));
            String own = next();
            text.append('[').append(inputCount++).append(":a:0]aresample=").append(SOUND_RATE).append(",atrim=start=").append(number(music.skip()))
                    .append(":duration=").append(number(seconds)).append(",asetpts=PTS-STARTPTS,volume=").append(number(music.decibels())).append("dB,afade=t=out:st=")
                    .append(number(Math.max(0, seconds - MUSIC_FADE))).append(":d=").append(number(MUSIC_FADE)).append('[').append(own).append("];");
            if (!hasSound()) {
                soundAt = own;
                return;
            }
            flushSound(next());
            String mixed = next();
            text.append('[').append(soundAt).append("][").append(own).append("]amix=inputs=2:duration=first:normalize=0,alimiter=limit=0.97:level=disabled[").append(mixed).append("];");
            soundAt = mixed;
        }

        VideoPlan plan(boolean picture, boolean tone, List<String> end) {
            if (picture) flushPicture("v");
            if (tone) flushSound("a");
            List<String> a = new ArrayList<>(inputs);
            a.addAll(List.of("-filter_complex", text.substring(0, text.length() - 1)));
            if (picture) a.addAll(List.of("-map", "[v]"));
            if (tone) a.addAll(List.of("-map", "[a]"));
            a.addAll(end);
            return new VideoPlan(List.copyOf(a), files);
        }
    }

    // ---------------------------------------------------------------- Schreiben

    /** Der Befehl zum Kopieren, mit Anfuehrungszeichen, wo sie noetig sind. */
    String command() {
        StringBuilder out = new StringBuilder("ffmpeg");
        for (String a : arguments) out.append(' ').append(a.matches("[\\w.:/\\\\+=-]+") ? a : '"' + a + '"');
        return out.toString();
    }

    private static String time(long millis) {
        return String.format(Locale.ROOT, "%.3f", millis / 1000.0);
    }

    private static String number(double value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }
}
