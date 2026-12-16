package dev.nox.git;

import dev.nox.core.Settings;
import dev.nox.core.Settings.BarStyle;
import dev.nox.ext.AppContext;
import dev.nox.ui.Ui;
import javafx.animation.Interpolator;
import javafx.animation.ScaleTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Die Git-Leiste: Pfad / Branch / Unstaged / Staged / lokale / eingehende Commits. Nur in Repos sichtbar. */
public final class GitBar extends Region {
    private static final double HEIGHT = 34;

    private final AppContext app;
    private final HBox row = new HBox();
    private final ScrollPane scroller = new ScrollPane(row);
    private final Map<String, SegmentNode> nodes = new LinkedHashMap<>();
    private Path directory;
    private GitStatus sample;

    public GitBar(AppContext app) {
        this(app, true);
        app.git.statusProperty().addListener((o, a, b) -> update());
        app.settings.onChange(s -> rebuild());
    }

    /** Leiste mit Beispieldaten fuer die Einstellungen; haengt nicht am echten Repository. */
    public static GitBar preview(AppContext app) {
        return new GitBar(app, false);
    }

    private GitBar(AppContext app, boolean live) {
        this.app = app;
        getStyleClass().add("git-bar");
        row.setAlignment(Pos.CENTER_LEFT);
        scroller.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroller.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroller.setFitToHeight(true);
        scroller.setPannable(true);
        getChildren().add(scroller);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);
        setMinHeight(0);
        setPrefHeight(0);
        if (live) rebuild();
    }

    public void showSample(GitStatus status, Path dir) {
        sample = status;
        directory = dir;
        rebuild();
    }

    public void setDirectory(Path dir) {
        directory = dir;
        update();
    }

    /** Segmente in der eingestellten Reihenfolge; unbekannte (neue) kommen ans Ende. */
    public static List<GitSegment> ordered(List<GitSegment> available, List<String> order) {
        List<GitSegment> result = new ArrayList<>();
        for (String id : order) {
            available.stream().filter(s -> s.id().equals(id) && !result.contains(s)).findFirst().ifPresent(result::add);
        }
        available.stream().filter(s -> !result.contains(s)).forEach(result::add);
        return result;
    }

    private void rebuild() {
        Settings.Git prefs = app.prefs().git;
        nodes.clear();
        row.getChildren().clear();
        row.getStyleClass().removeIf(c -> c.startsWith("style-"));
        row.getStyleClass().add("style-" + prefs.barStyle.name().toLowerCase());
        row.setSpacing(prefs.barStyle == BarStyle.POWERLINE ? -SegmentNode.ARROW + 3 : 6);
        for (GitSegment s : ordered(app.gitSegments, prefs.segmentOrder)) {
            if (prefs.hiddenSegments.contains(s.id())) continue;
            SegmentNode node = new SegmentNode(s, prefs.barStyle);
            node.setOnMouseClicked(e -> app.commands.run(s.id().equals("branch") ? "git.branch" : "git.panel"));
            nodes.put(s.id(), node);
            row.getChildren().add(node);
        }
        update();
    }

    private void update() {
        GitStatus status = sample != null ? sample : app.git.status();
        boolean show = sample != null || status != null && app.prefs().git.barEnabled;
        double target = show ? HEIGHT : 0;
        if (getPrefHeight() != target && (shownTarget != target)) {
            shownTarget = target;
            Ui.animate(prefHeightProperty(), target, 220, null);
        }
        if (!show) return;
        Path dir = directory == null ? status.root() : directory;
        boolean first = true;
        for (GitSegment s : ordered(app.gitSegments, app.prefs().git.segmentOrder)) {
            SegmentNode node = nodes.get(s.id());
            if (node == null) continue;
            GitSegment.View view = s.render().apply(status, dir);
            boolean visible = view != null && (!view.empty() || app.prefs().git.showEmptySegments);
            node.setVisible(visible);
            node.setManaged(visible);
            if (!visible) continue;
            node.show(view, first);
            first = false;
        }
    }

    private double shownTarget;

    @Override
    protected void layoutChildren() {
        // Beim Ein- und Ausfahren bleibt der Inhalt gleich hoch und wird nur abgeschnitten.
        scroller.resizeRelocate(10, 0, Math.max(0, getWidth() - 20), HEIGHT);
    }

    @Override
    protected double computeMaxHeight(double width) {
        return getPrefHeight();
    }

    /** Ein Feld; in Powerline-Optik mit Pfeilspitze, die in das naechste Feld ragt. */
    private static final class SegmentNode extends Region {
        static final double ARROW = 9;
        private final HBox box;
        private final Label text = new Label();
        private final Polygon shape = new Polygon();
        private final boolean powerline;
        private boolean first;

        SegmentNode(GitSegment s, BarStyle style) {
            powerline = style == BarStyle.POWERLINE;
            getStyleClass().addAll("git-segment", "tone-" + s.tone());
            Node icon = Ui.icon(s.icon(), "segment-icon");
            text.getStyleClass().add("segment-text");
            box = new HBox(6, icon, text);
            box.setAlignment(Pos.CENTER_LEFT);
            shape.getStyleClass().add("segment-shape");
            shape.setManaged(false);
            shape.setVisible(powerline);
            getChildren().addAll(shape, box);
            javafx.scene.control.Tooltip.install(this, Ui.tooltip(s.label()));
        }

        void show(GitSegment.View view, boolean isFirst) {
            if (first != isFirst) {
                first = isFirst;
                requestLayout();
            }
            getStyleClass().remove("empty");
            if (view.empty()) getStyleClass().add("empty");
            if (view.text().equals(text.getText())) return;
            boolean initial = text.getText().isEmpty();
            text.setText(view.text());
            if (!initial && Ui.animations()) pop();
        }

        private void pop() {
            ScaleTransition t = new ScaleTransition(Duration.millis(160), text);
            t.setFromX(1);
            t.setFromY(1);
            t.setToX(1.35);
            t.setToY(1.35);
            t.setAutoReverse(true);
            t.setCycleCount(2);
            t.setInterpolator(Interpolator.EASE_BOTH);
            t.play();
        }

        private double left() {
            return powerline ? (first ? 12 : ARROW + 11) : 10;
        }

        private double right() {
            return powerline ? ARROW + 8 : 10;
        }

        @Override
        protected double computePrefWidth(double h) {
            return Math.ceil(left() + box.prefWidth(-1) + right());
        }

        @Override
        protected double computeMinWidth(double h) {
            return computePrefWidth(h);
        }

        @Override
        protected double computePrefHeight(double w) {
            return 24;
        }

        @Override
        protected double computeMaxHeight(double w) {
            return 24;
        }

        @Override
        protected void layoutChildren() {
            double w = getWidth();
            double h = getHeight();
            if (powerline) {
                if (first) shape.getPoints().setAll(0.0, 0.0, w - ARROW, 0.0, w, h / 2, w - ARROW, h, 0.0, h);
                else shape.getPoints().setAll(0.0, 0.0, w - ARROW, 0.0, w, h / 2, w - ARROW, h, 0.0, h, ARROW, h / 2);
            }
            box.resizeRelocate(left(), 0, w - left() - right(), h);
        }
    }
}
