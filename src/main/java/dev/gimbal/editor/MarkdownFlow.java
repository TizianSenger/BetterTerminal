package dev.gimbal.editor;

import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.shape.ClosePath;
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.PathElement;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.util.ArrayList;
import java.util.List;

/** Ein Absatz: Text mit hinterlegtem Code und Bildern, die nie breiter werden als der Platz. */
final class MarkdownFlow extends TextFlow {
    static final String CODE = "md-inline-code";
    private static final double CHIP_INSET = 3;
    private static final double LONGEST_WORD = 220;

    private final Text probe = new Text();
    private final Path chips = new Path();

    MarkdownFlow() {
        getStyleClass().add("md-flow");
        setMinWidth(0);
        chips.setManaged(false);
        chips.getStyleClass().add("md-chip");
    }

    /** Nach dem Fuellen aufrufen: hinterlegt den Code im Text. */
    MarkdownFlow done() {
        if (getChildren().stream().anyMatch(MarkdownFlow::isCode)) getChildren().add(0, chips);
        return this;
    }

    private static boolean isCode(Node n) {
        return n instanceof Text && n.getStyleClass().contains(CODE);
    }

    // ---------------------------------------------------------------- Breite

    private List<ImageView> images() {
        return getChildren().stream().filter(ImageView.class::isInstance).map(ImageView.class::cast)
                .filter(v -> v.getImage() != null).toList();
    }

    private static double natural(ImageView v) {
        Image i = v.getImage();
        return i == null ? 0 : i.getWidth();
    }

    private void fit(double width) {
        for (ImageView v : images()) {
            double w = Math.max(16, Math.min(natural(v), width));
            if (Math.abs(v.getFitWidth() - w) > 0.5) v.setFitWidth(w);
        }
    }

    /** So breit, dass kein Wort zerrissen wird. Sehr lange Woerter, etwa Pfade, duerfen umbrechen. */
    double wordWidth() {
        double widest = 0;
        for (Node n : getChildren()) {
            if (n instanceof ImageView v) widest = Math.max(widest, natural(v));
            if (!(n instanceof Text t)) continue;
            probe.setFont(t.getFont());
            for (String word : t.getText().split("\\s+")) {
                probe.setText(word);
                widest = Math.max(widest, probe.getLayoutBounds().getWidth());
            }
        }
        return Math.ceil(Math.min(widest, LONGEST_WORD)) + 1;
    }

    @Override
    protected double computePrefWidth(double height) {
        double shrunk = images().stream().mapToDouble(v -> natural(v) - v.getFitWidth()).sum();
        return Math.ceil(super.computePrefWidth(height) + shrunk) + 1;
    }

    @Override
    protected double computePrefHeight(double width) {
        if (width > 0) fit(width);
        return super.computePrefHeight(width);
    }

    // ---------------------------------------------------------------- Code im Text

    @Override
    protected void layoutChildren() {
        fit(getWidth());
        super.layoutChildren();
        List<PathElement> shape = new ArrayList<>();
        int at = 0;
        for (Node n : getManagedChildren()) {
            int length = n instanceof Text t ? t.getText().length() : 1;
            if (isCode(n)) addChips(rangeShape(at, at + length), shape);
            at += length;
        }
        chips.getElements().setAll(shape);
    }

    /** Die Umrisse reichen ueber die ganze Zeilenhoehe; etwas flacher beruehren sich zwei Zeilen nicht. */
    private static void addChips(PathElement[] range, List<PathElement> out) {
        List<double[]> corners = new ArrayList<>();
        for (PathElement e : range) {
            if (e instanceof MoveTo m) {
                addChip(corners, out);
                corners.add(new double[]{m.getX(), m.getY()});
            } else if (e instanceof LineTo l) {
                corners.add(new double[]{l.getX(), l.getY()});
            }
        }
        addChip(corners, out);
    }

    private static void addChip(List<double[]> corners, List<PathElement> out) {
        if (corners.isEmpty()) return;
        double left = corners.stream().mapToDouble(c -> c[0]).min().orElse(0);
        double right = corners.stream().mapToDouble(c -> c[0]).max().orElse(0);
        double top = corners.stream().mapToDouble(c -> c[1]).min().orElse(0) + CHIP_INSET;
        double bottom = corners.stream().mapToDouble(c -> c[1]).max().orElse(0) - CHIP_INSET;
        corners.clear();
        if (right <= left || bottom <= top) return;
        out.addAll(List.of(new MoveTo(left, top), new LineTo(right, top), new LineTo(right, bottom), new LineTo(left, bottom), new ClosePath()));
    }
}
