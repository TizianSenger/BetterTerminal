package dev.gimbal.editor;

import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Tabelle mit Spalten wie im Browser: Kurze Spalten bekommen ihre volle Breite, den Rest teilen sich die langen, und
 * Woerter werden nicht zerrissen. Ein GridPane kann das nicht, es kennt den Umbruch der Texte nicht.
 */
final class MarkdownTable extends Region {
    private static final double NARROWEST = 36;

    private record Cell(StackPane box, MarkdownFlow flow) {}

    private final List<List<Cell>> rows = new ArrayList<>();
    private boolean measured;
    private double[] min = {};
    private double[] max = {};

    MarkdownTable() {
        getStyleClass().add("md-table");
    }

    void addRow(List<MarkdownFlow> flows, boolean header) {
        List<Cell> row = new ArrayList<>();
        for (MarkdownFlow f : flows) {
            StackPane box = new StackPane(f);
            box.setAlignment(Pos.TOP_LEFT);
            box.getStyleClass().add("md-cell");
            if (header) box.getStyleClass().add("md-head");
            row.add(new Cell(box, f));
            getChildren().add(box);
        }
        rows.add(row);
    }

    /**
     * Verteilt die Breite.
     *
     * @param min       je Spalte das laengste Wort
     * @param max       je Spalte der Text ohne Umbruch
     * @param available Breite der Tabelle; reicht sie nicht einmal fuer die Woerter, bleibt es bei min
     */
    static double[] widths(double[] min, double[] max, double available) {
        if (Arrays.stream(max).sum() <= available) return max.clone();
        if (Arrays.stream(min).sum() >= available) return min.clone();
        double[] out = new double[max.length];
        boolean[] fixed = new boolean[max.length];
        // Erst alle Spalten, die mit einem gleichen Anteil ohne Umbruch auskommen
        for (int i = shortColumn(min, max, fixed, available - sum(out, fixed, true)); i >= 0;
             i = shortColumn(min, max, fixed, available - sum(out, fixed, true))) {
            out[i] = max[i];
            fixed[i] = true;
        }
        // Dann die langen nach Textmenge, aber keine schmaler als ihr laengstes Wort
        while (true) {
            double rest = available - sum(out, fixed, true);
            double[] weights = Arrays.stream(max).map(Math::sqrt).toArray();
            double weight = sum(weights, fixed, false);
            int squeezed = -1;
            for (int i = 0; i < out.length; i++) {
                if (fixed[i]) continue;
                out[i] = rest * weights[i] / weight;
                if (out[i] < min[i]) squeezed = i;
            }
            if (squeezed < 0) return out;
            out[squeezed] = min[squeezed];
            fixed[squeezed] = true;
        }
    }

    /** Eine offene Spalte, die ganz hineinpasst und den anderen genug fuer ihre Woerter laesst; -1 = keine. */
    private static int shortColumn(double[] min, double[] max, boolean[] fixed, double rest) {
        int open = 0;
        for (boolean f : fixed) if (!f) open++;
        for (int i = 0; i < max.length; i++) {
            if (!fixed[i] && max[i] <= rest / open && sum(min, fixed, false) - min[i] <= rest - max[i]) return i;
        }
        return -1;
    }

    private static double sum(double[] values, boolean[] fixed, boolean wanted) {
        double s = 0;
        for (int i = 0; i < values.length; i++) if (fixed[i] == wanted) s += values[i];
        return s;
    }

    private void measure() {
        if (measured) return;
        int columns = rows.stream().mapToInt(List::size).max().orElse(0);
        min = new double[columns];
        max = new double[columns];
        for (List<Cell> row : rows) {
            for (int c = 0; c < row.size(); c++) {
                Cell cell = row.get(c);
                double padding = cell.box.snappedLeftInset() + cell.box.snappedRightInset();
                min[c] = Math.max(min[c], Math.max(NARROWEST, cell.flow.wordWidth() + padding));
                max[c] = Math.max(max[c], Math.max(min[c], cell.flow.prefWidth(-1) + padding));
            }
        }
        measured = true;
    }

    @Override
    public void requestLayout() {
        measured = false; // anderer Text, andere Schrift oder ein Bild ist da
        super.requestLayout();
    }

    @Override
    public Orientation getContentBias() { return Orientation.HORIZONTAL; }

    @Override
    protected double computeMinWidth(double height) {
        measure();
        return Math.ceil(Arrays.stream(min).sum());
    }

    @Override
    protected double computePrefWidth(double height) {
        measure();
        return Math.ceil(Arrays.stream(max).sum());
    }

    private double[] widths(double available) {
        measure();
        return widths(min, max, available);
    }

    private static double height(List<Cell> row, double[] widths) {
        double h = 0;
        for (int c = 0; c < row.size(); c++) h = Math.max(h, row.get(c).box.prefHeight(widths[c]));
        return Math.ceil(h);
    }

    @Override
    protected double computePrefHeight(double width) {
        double[] widths = widths(width > 0 ? width : Double.MAX_VALUE);
        return rows.stream().mapToDouble(r -> height(r, widths)).sum();
    }

    @Override
    protected void layoutChildren() {
        double[] widths = widths(getWidth());
        double y = 0;
        for (List<Cell> row : rows) {
            double h = height(row, widths);
            double x = 0;
            for (int c = 0; c < row.size(); c++) {
                // auf ganzen Pixeln, sonst blitzt zwischen zwei Zellen der Hintergrund durch
                double start = Math.round(x);
                x += widths[c];
                row.get(c).box.resizeRelocate(start, y, Math.round(x) - start, h);
            }
            y += h;
        }
    }
}
