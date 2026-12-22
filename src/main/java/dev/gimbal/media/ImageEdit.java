package dev.gimbal.media;

import dev.gimbal.media.ImageOps.Mark;
import dev.gimbal.media.ImageOps.Shape;
import dev.gimbal.raw.RawPhoto;
import dev.gimbal.raw.RawPhoto.Settings;

import java.awt.geom.Line2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Eine Bildbearbeitung ohne Oberflaeche: das Original und eine Liste von Schritten. Jede Aenderung ergibt einen neuen
 * Stand; Rueckgaengig und Wiederholen gehen durch die Staende, beliebig weit. Das Original wird nie veraendert.
 *
 * <p>Die Schritte zu aendern ist sofort fertig, {@link #render()} rechnet und gehoert in den Hintergrund. Beides darf
 * gleichzeitig passieren.
 */
public final class ImageEdit {
    /** Ein Schritt. Gleich ist nur derselbe Schritt, daran erkennt render(), was schon berechnet ist. */
    public static final class Step {
        private final UnaryOperator<BufferedImage> work;
        private final boolean geometry;
        private final Mark mark;
        private final Style style;
        /** Wohin die Bereiche dabei wandern, und zurueck. */
        private final UnaryOperator<Area> follow;
        private final UnaryOperator<Area> back;
        /** Nur bei der KI: dasselbe ohne sie, fuer den Vergleich mit vorher. */
        private final UnaryOperator<BufferedImage> plain;
        /** Nur bei Rohdaten: wie entwickelt wird. */
        private Settings settings;

        private Step(UnaryOperator<BufferedImage> work, boolean geometry, Mark mark, Style style) {
            this(work, geometry, mark, style, UnaryOperator.identity(), UnaryOperator.identity(), null);
        }

        private Step(UnaryOperator<BufferedImage> work, boolean geometry, Mark mark, Style style, UnaryOperator<Area> follow, UnaryOperator<Area> back,
                     UnaryOperator<BufferedImage> plain) {
            this.work = work;
            this.geometry = geometry;
            this.mark = mark;
            this.style = style;
            this.follow = follow;
            this.back = back;
            this.plain = plain;
        }

        /** Farben und Inhalt; jeder Bildpunkt bleibt an seinem Platz. */
        public static Step paint(UnaryOperator<BufferedImage> work) {
            return new Step(work, false, null, null);
        }

        /** Danach liegen die Bildpunkte woanders, aber alles noch im selben Verhaeltnis: eine neue Groesse. */
        public static Step reshape(UnaryOperator<BufferedImage> work) {
            return new Step(work, true, null, null);
        }

        /** Zuschneiden, Drehen, Rand. @param follow wohin die Bereiche dabei wandern */
        static Step reshape(UnaryOperator<BufferedImage> work, UnaryOperator<Area> follow) {
            return reshape(work, follow, UnaryOperator.identity());
        }

        /** @param back nimmt follow zurueck; noetig, wenn der Schritt an einem Regler haengt */
        static Step reshape(UnaryOperator<BufferedImage> work, UnaryOperator<Area> follow, UnaryOperator<Area> back) {
            return new Step(work, true, null, null, follow, back, null);
        }

        /** Rohdaten, anders entwickelt als am Anfang; davon gibt es hoechstens einen Schritt, und der ist der erste. */
        private static Step raw(RawPhoto photo, Settings settings) {
            Step s = new Step(img -> photo.develop(settings), false, null, null, UnaryOperator.identity(), UnaryOperator.identity(), UnaryOperator.identity());
            s.settings = settings;
            return s;
        }

        /** Eine Markierung; sie laesst sich danach noch verschieben und loeschen. */
        public static Step mark(Mark mark) {
            return new Step(img -> ImageOps.draw(img, mark), false, mark, null);
        }

        /**
         * Ein Schritt der KI: Das Ergebnis liegt schon vor. Neu gerechnet wird nur, wenn sich davor etwas geaendert hat.
         *
         * @param geometry die Bildpunkte liegen danach woanders
         * @param again    rechnet noch einmal
         */
        static Step ready(BufferedImage in, BufferedImage out, boolean geometry, UnaryOperator<BufferedImage> again) {
            return new Step(img -> same(img, in) ? out : again.apply(img), geometry, null, null, UnaryOperator.identity(), UnaryOperator.identity(),
                    geometry ? img -> ImageOps.resize(img, out.getWidth(), out.getHeight()) : UnaryOperator.identity());
        }

        private static boolean same(BufferedImage a, BufferedImage b) {
            if (a == b) return true;
            int w = a.getWidth();
            int h = a.getHeight();
            return w == b.getWidth() && h == b.getHeight() && java.util.Arrays.equals(a.getRGB(0, 0, w, h, null, 0, w), b.getRGB(0, 0, w, h, null, 0, w));
        }

        /** Look und Farbregler; davon gibt es hoechstens einen Schritt. */
        private static Step style(Style style) {
            return new Step(img -> Develop.apply(img, style), false, null, style);
        }

        public Mark mark() {
            return mark;
        }
    }

    private record Rendered(List<Step> steps, BufferedImage image) {}

    private final BufferedImage original;
    private final History<List<Step>> history = new History<>(List.of());
    /** Das letzte Ergebnis und das Bild vor dem letzten Schritt; so bleiben Regler auch bei grossen Fotos fluessig. */
    private Rendered result;
    private Rendered before;

    public ImageEdit(BufferedImage original) {
        this.original = ImageOps.argb(original);
    }

    public BufferedImage original() {
        return original;
    }

    public List<Step> steps() {
        return history.now();
    }

    public synchronized void add(Step step) {
        List<Step> next = new ArrayList<>(steps());
        int at = 0;
        while (at < next.size() && next.get(at).style == null) at++;
        // Farben gelten nach dem Zuschneiden, sonst schnitte es die Vignette ab. Auch wenn schon Markierungen danach
        // kamen: Die KI, Auswahlen und Bereiche rechnen mit dem Bild vor den Farben und brauchen es fertig gedreht.
        if (step.geometry && at < next.size()) {
            Style now = next.remove(at).style;
            next.add(step);
            next.add(followed(step, now));
        } else {
            next.add(step);
        }
        history.push(List.copyOf(next));
    }

    /** Die Farben nach diesem Schritt: Bereiche bleiben an ihrer Stelle im Bild. */
    private static Step followed(Step step, Style now) {
        return Step.style(now.with(now.areas().stream().map(step.follow).toList()));
    }

    /** Bis hier ist es das Bild selbst; danach kommen Farben, Markierungen und Geschwaerztes. */
    private static int below(List<Step> steps) {
        for (int i = 0; i < steps.size(); i++) if (steps.get(i).style != null) return i;
        for (int i = steps.size(); i > 0; i--) if (steps.get(i - 1).geometry) return i;
        return !steps.isEmpty() && steps.get(0).settings != null ? 1 : 0;
    }

    /** Wie die Rohdaten gerade entwickelt werden. */
    Settings developed() {
        List<Step> steps = steps();
        return steps.isEmpty() || steps.get(0).settings == null ? Settings.NONE : steps.get(0).settings;
    }

    /** Entwickelt die Rohdaten anders; alles, was danach kam, gilt weiter. */
    synchronized void develop(RawPhoto photo, Settings settings) {
        if (settings.equals(developed())) return;
        List<Step> next = new ArrayList<>(steps());
        if (!next.isEmpty() && next.get(0).settings != null) next.remove(0);
        if (!settings.equals(Settings.NONE)) next.add(0, Step.raw(photo, settings));
        history.push(List.copyOf(next));
    }

    /** Das Bild ohne Farben und Markierungen; damit arbeitet die KI. Blockiert. */
    BufferedImage base() {
        List<Step> steps = steps();
        return renderAside(steps.subList(0, below(steps)));
    }

    /**
     * Fuegt etwas unter den Farben und Markierungen ein. Die bleiben aenderbar, und ein Regler loest die KI nicht noch
     * einmal aus.
     *
     * @param scale so viel groesser ist das Bild danach; Markierungen wachsen mit
     */
    synchronized void insertBelow(Step step, double scale) {
        List<Step> next = new ArrayList<>(steps());
        int at = below(next);
        if (scale != 1) {
            // Geschwaerztes laesst sich nicht mitvergroessern; dann kommt der Schritt eben zuletzt
            if (next.subList(at, next.size()).stream().anyMatch(s -> s.style == null && s.mark == null)) at = next.size();
            for (int i = at; i < next.size(); i++) if (next.get(i).mark != null) next.set(i, Step.mark(scaled(next.get(i).mark, scale)));
        }
        next.add(at, step);
        history.push(List.copyOf(next));
    }

    /** False, wenn etwas dabei ist, das sich nicht mitvergroessern laesst. */
    boolean canScale() {
        List<Step> steps = steps();
        return steps.subList(below(steps), steps.size()).stream().allMatch(s -> s.style != null || s.mark != null);
    }

    private static Mark scaled(Mark m, double f) {
        return new Mark(m.shape(), m.points().stream().map(p -> new double[]{p[0] * f, p[1] * f}).toList(), m.argb(), m.width() * f, m.text());
    }

    /** Look und Farben, wie sie jetzt gelten. */
    Style style() {
        return steps().stream().map(s -> s.style).filter(Objects::nonNull).findFirst().orElse(Style.NONE);
    }

    /**
     * Setzt Look und Farben. Sie bleiben ein einziger Schritt, unter den Markierungen: Ein Pfeil behaelt seine Farbe.
     *
     * @param amend aendert den jetzigen Stand, statt einen neuen anzulegen; fuer Regler, an denen noch gezogen wird
     */
    synchronized void style(Style style, boolean amend) {
        List<Step> next = styled(style);
        if (amend) history.amend(next);
        else history.push(next);
    }

    /** Die Schritte, wie sie mit diesem Aussehen waeren; zum Ausprobieren, ohne etwas zu aendern. */
    synchronized List<Step> styled(Style style) {
        List<Step> next = new ArrayList<>(steps());
        int at = 0;
        while (at < next.size() && next.get(at).style == null) at++;
        if (at < next.size()) {
            next.remove(at);
        } else {
            while (at > 0 && next.get(at - 1).mark != null) at--;
        }
        next.add(at, Step.style(style));
        return List.copyOf(next);
    }

    /** Das Bild ohne Farben und ohne die KI, aber genauso zugeschnitten und beschriftet: der Vergleich mit vorher. */
    synchronized List<Step> unedited() {
        return styled(Style.NONE).stream().map(s -> s.plain == null ? s : new Step(s.plain, s.geometry, null, null)).toList();
    }

    /** Tauscht einen Schritt aus, etwa eine verschobene Markierung. Laesst sich rueckgaengig machen. */
    public synchronized void replace(Step old, Step now) {
        int i = steps().indexOf(old);
        if (i < 0) return;
        List<Step> next = new ArrayList<>(steps());
        next.set(i, now);
        history.push(List.copyOf(next));
    }

    public synchronized void remove(Step step) {
        List<Step> next = new ArrayList<>(steps());
        if (next.remove(step)) history.push(List.copyOf(next));
    }

    /**
     * Aendert den letzten Schritt, ohne einen neuen Stand anzulegen. Fuer Regler: Einmal ziehen ist einmal rueckgaengig,
     * egal wie viele Zwischenwerte es gab.
     */
    public synchronized void amend(Step last, Step now) {
        if (!isLatest(last)) return;
        List<Step> next = new ArrayList<>(steps());
        int at = next.indexOf(last);
        next.set(at, now);
        if (at + 1 < next.size()) {
            Style style = next.get(at + 1).style;
            next.set(at + 1, followed(now, style.with(style.areas().stream().map(last.back).toList())));
        }
        history.amend(List.copyOf(next));
    }

    /** True, wenn nach diesem Schritt hoechstens noch die Farben kommen. */
    synchronized boolean isLatest(Step step) {
        List<Step> steps = steps();
        int at = steps.indexOf(step);
        return at >= 0 && (at == steps.size() - 1 || at == steps.size() - 2 && steps.get(at + 1).style != null);
    }

    public boolean canUndo() {
        return history.canUndo();
    }

    public boolean canRedo() {
        return history.canRedo();
    }

    public void undo() {
        history.undo();
    }

    public void redo() {
        history.redo();
    }

    /** True, wenn das Bild anders ist als zuletzt gespeichert. */
    public boolean modified() {
        return history.modified();
    }

    /** @param steps der gespeicherte Stand; inzwischen kann schon weitergearbeitet worden sein */
    public void saved(List<Step> steps) {
        history.saved(steps);
    }

    // ---------------------------------------------------------------- Rechnen

    public BufferedImage render() {
        return render(steps());
    }

    /** Berechnet das Bild nach diesen Schritten. Blockiert. */
    public BufferedImage render(List<Step> steps) {
        Rendered from = start(steps);
        BufferedImage image = from.image();
        BufferedImage previous = from.steps().size() == steps.size() ? null : image;
        for (int i = from.steps().size(); i < steps.size(); i++) {
            previous = image;
            image = steps.get(i).work.apply(image);
        }
        synchronized (this) {
            if (previous != null) before = new Rendered(steps.subList(0, steps.size() - 1), previous);
            result = new Rendered(steps, image);
        }
        return image;
    }

    /** Wie {@link #render(List)}, merkt sich das Ergebnis aber nicht; fuer etwas, das nur daneben gezeigt wird. */
    BufferedImage renderAside(List<Step> steps) {
        BufferedImage image = original;
        for (Step s : steps) image = s.work.apply(image);
        return image;
    }

    /** Das am weitesten fortgeschrittene fertige Bild, auf dem diese Schritte aufbauen. */
    private synchronized Rendered start(List<Step> steps) {
        Rendered best = new Rendered(List.of(), original);
        for (Rendered r : new Rendered[]{before, result}) {
            if (r == null) continue;
            int n = r.steps().size();
            if (n >= best.steps().size() && n <= steps.size() && steps.subList(0, n).equals(r.steps())) best = r;
        }
        return best;
    }

    // ---------------------------------------------------------------- Markierungen

    /** Markierungen, die noch an ihrer Stelle liegen: alle nach dem letzten Zuschneiden oder Drehen, oberste zuerst. */
    private List<Step> marks() {
        List<Step> out = new ArrayList<>();
        List<Step> steps = steps();
        for (int i = steps.size() - 1; i >= 0 && !steps.get(i).geometry; i--) {
            if (steps.get(i).mark != null) out.add(steps.get(i));
        }
        return out;
    }

    /** Die oberste Markierung an dieser Stelle; null = keine. @param slack so weit darf man danebenliegen */
    public Step markAt(double x, double y, double slack) {
        return marks().stream().filter(s -> hits(s.mark, x, y, slack)).findFirst().orElse(null);
    }

    private static boolean hits(Mark m, double x, double y, double slack) {
        List<double[]> p = m.points();
        double near = slack + m.width() / 2;
        return switch (m.shape()) {
            case LINE, ARROW -> distance(p.get(0), p.get(p.size() - 1), x, y) <= near;
            case PEN -> {
                for (int i = 1; i < p.size(); i++) if (distance(p.get(i - 1), p.get(i), x, y) <= near) yield true;
                yield p.size() == 1 && Math.hypot(p.get(0)[0] - x, p.get(0)[1] - y) <= near;
            }
            default -> {
                double[] b = ImageOps.bounds(m);
                yield x >= b[0] - slack && y >= b[1] - slack && x <= b[2] + slack && y <= b[3] + slack;
            }
        };
    }

    private static double distance(double[] a, double[] b, double x, double y) {
        return Line2D.ptSegDist(a[0], a[1], b[0], b[1], x, y);
    }

    public static Mark moved(Mark m, double dx, double dy) {
        List<double[]> points = m.points().stream().map(p -> new double[]{p[0] + dx, p[1] + dy}).toList();
        return new Mark(m.shape(), points, m.argb(), m.width(), m.text());
    }

    /** Die naechste Nummer fuer Schritt-fuer-Schritt-Anleitungen. */
    public int nextNumber() {
        return 1 + (int) steps().stream().filter(s -> s.mark != null && s.mark.shape() == Shape.STEP).count();
    }
}
