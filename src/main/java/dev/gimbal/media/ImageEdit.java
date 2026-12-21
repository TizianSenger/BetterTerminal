package dev.gimbal.media;

import dev.gimbal.media.ImageOps.Mark;
import dev.gimbal.media.ImageOps.Shape;

import java.awt.geom.Line2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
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

        private Step(UnaryOperator<BufferedImage> work, boolean geometry, Mark mark) {
            this.work = work;
            this.geometry = geometry;
            this.mark = mark;
        }

        /** Farben und Inhalt; jeder Bildpunkt bleibt an seinem Platz. */
        public static Step paint(UnaryOperator<BufferedImage> work) {
            return new Step(work, false, null);
        }

        /** Zuschneiden, Drehen, Groesse: Danach liegen die Bildpunkte woanders. */
        public static Step reshape(UnaryOperator<BufferedImage> work) {
            return new Step(work, true, null);
        }

        /** Eine Markierung; sie laesst sich danach noch verschieben und loeschen. */
        public static Step mark(Mark mark) {
            return new Step(img -> ImageOps.draw(img, mark), false, mark);
        }

        public Mark mark() {
            return mark;
        }
    }

    private record Rendered(List<Step> steps, BufferedImage image) {}

    private final BufferedImage original;
    private final List<List<Step>> states = new ArrayList<>(List.of(List.of()));
    private int current;
    private List<Step> saved = List.of();
    /** Das letzte Ergebnis und das Bild vor dem letzten Schritt; so bleiben Regler auch bei grossen Fotos fluessig. */
    private Rendered result;
    private Rendered before;

    public ImageEdit(BufferedImage original) {
        this.original = ImageOps.argb(original);
    }

    public BufferedImage original() {
        return original;
    }

    public synchronized List<Step> steps() {
        return states.get(current);
    }

    public synchronized void add(Step step) {
        List<Step> next = new ArrayList<>(steps());
        next.add(step);
        push(next);
    }

    /** Tauscht einen Schritt aus, etwa eine verschobene Markierung. Laesst sich rueckgaengig machen. */
    public synchronized void replace(Step old, Step now) {
        int i = steps().indexOf(old);
        if (i < 0) return;
        List<Step> next = new ArrayList<>(steps());
        next.set(i, now);
        push(next);
    }

    public synchronized void remove(Step step) {
        List<Step> next = new ArrayList<>(steps());
        if (next.remove(step)) push(next);
    }

    /**
     * Aendert den letzten Schritt, ohne einen neuen Stand anzulegen. Fuer Regler: Einmal ziehen ist einmal rueckgaengig,
     * egal wie viele Zwischenwerte es gab.
     */
    public synchronized void amend(Step last, Step now) {
        List<Step> steps = steps();
        if (steps.isEmpty() || steps.get(steps.size() - 1) != last) return;
        List<Step> next = new ArrayList<>(steps);
        next.set(next.size() - 1, now);
        states.set(current, List.copyOf(next));
    }

    private void push(List<Step> next) {
        states.subList(current + 1, states.size()).clear();
        states.add(List.copyOf(next));
        current++;
    }

    public synchronized boolean canUndo() {
        return current > 0;
    }

    public synchronized boolean canRedo() {
        return current < states.size() - 1;
    }

    public synchronized void undo() {
        if (canUndo()) current--;
    }

    public synchronized void redo() {
        if (canRedo()) current++;
    }

    /** True, wenn das Bild anders ist als zuletzt gespeichert. */
    public synchronized boolean modified() {
        return !steps().equals(saved);
    }

    /** @param steps der gespeicherte Stand; inzwischen kann schon weitergearbeitet worden sein */
    public synchronized void saved(List<Step> steps) {
        saved = steps;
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
