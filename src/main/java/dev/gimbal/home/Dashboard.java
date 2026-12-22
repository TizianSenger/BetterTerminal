package dev.gimbal.home;

import dev.gimbal.core.Settings.Tile;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.HomeWidget;
import dev.gimbal.home.Grid.Slot;
import dev.gimbal.ui.Ui;
import javafx.animation.AnimationTimer;
import javafx.animation.Interpolator;
import javafx.animation.TranslateTransition;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Raster der Startseite. Widgets lassen sich auf jedes Feld ziehen, die anderen machen Platz; gerechnet wird in
 * {@link Grid}. Passt die Anordnung nicht in ein schmales Fenster, wird sie nur fuer die Anzeige umgebrochen. Erst wer
 * dort etwas verschiebt, speichert die umgebrochene.
 */
final class Dashboard extends Pane {
    private static final double GAP = Grid.GAP;
    private static final double ROW = 104;
    private static final int MAX_HEIGHT = 6;
    /** Freie Zeilen unter dem letzten Widget, damit man auch dorthin ziehen kann. */
    private static final int SPARE_ROWS = 2;
    /** So nah am Rand scrollt die Seite beim Ziehen mit. */
    private static final double SCROLL_EDGE = 48;

    private final AppContext app;
    private final Runnable onChanged;
    private final List<Frame> frames = new ArrayList<>();
    /** Zeigt beim Ziehen, wo das Widget landet. */
    private final Region ghost = new Region();
    /** false = der Nutzer hat nichts geaendert, dann haengt die Anordnung von der Breite ab. */
    private boolean custom;
    /** Platz je Rahmen, in derselben Reihenfolge wie frames. */
    private List<Slot> slots = List.of();
    /** Anordnung zu Beginn des Ziehens; null = es wird nicht gezogen. */
    private List<Slot> before;
    private int columns = 1;
    private double columnWidth = 150;
    private boolean editing;
    private boolean animate;
    private Frame dragged;

    /** @param onChanged laeuft nach jeder Aenderung und wenn die Anordnung umbricht oder wieder passt */
    Dashboard(AppContext app, Runnable onChanged) {
        this.app = app;
        this.onChanged = onChanged;
        getStyleClass().add("dashboard");
        ghost.getStyleClass().add("widget-ghost");
        ghost.setManaged(false);
        ghost.setVisible(false);
        custom = app.prefs().home.tiles != null;
        for (Tile t : custom ? app.prefs().home.tiles : Grid.standard(columns)) find(t.id).ifPresent(w -> frames.add(new Frame(w, t)));
        getChildren().add(ghost);
        getChildren().addAll(frames);
        // Die Widgets kommen kurz nacheinander, in der Reihenfolge, in der man liest
        for (int i = 0; i < frames.size(); i++) Ui.reveal(frames.get(i), 12, 40 + i * 45.0);
    }

    private Optional<HomeWidget> find(String id) {
        return app.homeWidgets.stream().filter(w -> w.id().equals(id)).findFirst();
    }

    // ---------------------------------------------------------------- Bearbeiten

    void setEditing(boolean on) {
        editing = on;
        frames.forEach(Frame::updateControls);
        requestLayout();
    }

    boolean contains(String id) {
        return frames.stream().anyMatch(f -> f.widget.id().equals(id));
    }

    /** Ist das Fenster gerade zu schmal fuer die gespeicherte Anordnung? */
    boolean wrapped() {
        return custom && !Grid.fits(tiles(columns), columns);
    }

    void add(HomeWidget w) {
        settle();
        Frame f = new Frame(w, new Tile(w.id(), w.width(), w.height()));
        frames.add(f);
        getChildren().add(f);
        f.updateControls();
        if (!wrapped()) save(Grid.arrange(tiles(columns), columns));
        else save(null);
        Ui.reveal(f, 10, 0);
    }

    void remove(String id) {
        settle();
        frames.removeIf(f -> {
            if (!f.widget.id().equals(id)) return false;
            getChildren().remove(f);
            return true;
        });
        save(null);
    }

    void reset() {
        app.settings.update(s -> s.home.tiles = null);
    }

    /** Macht aus der Standard-Anordnung eine eigene, die nicht mehr von der Breite abhaengt. */
    private void settle() {
        if (!custom) save(Grid.arrange(tiles(columns), columns));
    }

    /** @param placed neue Plaetze fuer alle Widgets; null = sie behalten ihre */
    private void save(List<Slot> placed) {
        if (placed != null) {
            int top = placed.stream().mapToInt(Slot::row).min().orElse(0);
            for (int i = 0; i < placed.size(); i++) {
                Slot s = placed.get(i);
                Tile t = frames.get(i).tile;
                t.column = s.column();
                t.row = s.row() - top;
                t.width = s.width();
                t.height = s.height();
            }
        }
        custom = true;
        List<Tile> now = new ArrayList<>(frames.stream().map(f -> f.tile).toList());
        app.settings.updateQuietly(s -> s.home.tiles = now);
        animate = true;
        requestLayout();
        onChanged.run();
    }

    /** Setzt ein Widget auf einen Platz und speichert. */
    private void put(Frame f, Slot target) {
        List<Slot> now = slots.size() == frames.size() ? slots : Grid.arrange(tiles(columns), columns);
        save(Grid.put(now, frames.indexOf(f), target));
        slots = Grid.arrange(tiles(columns), columns); // die naechste Taste kann vor dem Layout kommen
    }

    // ---------------------------------------------------------------- Anordnung

    private List<Tile> tiles(int cols) {
        if (custom) return frames.stream().map(f -> f.tile).toList();
        List<Tile> standard = Grid.standard(cols);
        return frames.stream().map(f -> standard.stream().filter(t -> t.id.equals(f.tile.id)).findFirst().orElse(f.tile)).toList();
    }

    private int columnsFor(double width) {
        return before != null ? columns : Grid.columns(width, custom ? Grid.needed(tiles(columns)) : 0);
    }

    @Override
    public javafx.geometry.Orientation getContentBias() {
        return javafx.geometry.Orientation.HORIZONTAL;
    }

    @Override
    protected double computePrefHeight(double width) {
        int cols = columnsFor(width < 0 ? getWidth() : width);
        List<Slot> all = before != null ? slots : Grid.arrange(tiles(cols), cols);
        int rows = all.stream().mapToInt(Slot::bottom).max().orElse(1) + (editing ? SPARE_ROWS : 0);
        return rows * (ROW + GAP) - GAP;
    }

    @Override
    protected double computeMinWidth(double height) {
        return 0;
    }

    @Override
    protected double computePrefWidth(double height) {
        return 600;
    }

    @Override
    protected void layoutChildren() {
        boolean wasWrapped = wrapped();
        columns = columnsFor(getWidth());
        columnWidth = (getWidth() - GAP * (columns - 1)) / columns;
        if (before == null) slots = Grid.arrange(tiles(columns), columns);
        for (int i = 0; i < frames.size(); i++) {
            Frame f = frames.get(i);
            double oldX = f.getLayoutX() + f.getTranslateX();
            double oldY = f.getLayoutY() + f.getTranslateY();
            place(f, slots.get(i));
            if (f == dragged) {
                f.setTranslateX(oldX - f.getLayoutX());
                f.setTranslateY(oldY - f.getLayoutY());
            } else if (animate && Ui.animations()
                    && (Double.compare(oldX, f.getLayoutX()) != 0 || Double.compare(oldY, f.getLayoutY()) != 0)) {
                f.glide(oldX - f.getLayoutX(), oldY - f.getLayoutY());
            }
        }
        animate = false;
        if (wasWrapped != wrapped()) javafx.application.Platform.runLater(onChanged);
    }

    private void place(Region r, Slot s) {
        r.resizeRelocate(Math.round(s.column() * (columnWidth + GAP)), s.row() * (ROW + GAP),
                Math.round(s.width() * columnWidth + (s.width() - 1) * GAP), s.height() * ROW + (s.height() - 1) * GAP);
    }

    // ---------------------------------------------------------------- Ziehen

    private void startDrag(Frame f) {
        before = slots;
        ghost.setVisible(true);
        place(ghost, slots.get(frames.indexOf(f)));
    }

    /** Zeigt, wie es aussaehe, wenn das Widget jetzt dort losgelassen wuerde. Gerechnet wird immer vom Anfang aus. */
    private void preview(Frame f, Slot target) {
        int i = frames.indexOf(f);
        if (target.equals(slots.get(i))) return;
        slots = Grid.put(before, i, target);
        place(ghost, target);
        animate = true;
        requestLayout();
    }

    private void endDrag() {
        if (before == null) return;
        List<Slot> result = slots;
        boolean moved = !result.equals(before);
        before = null;
        ghost.setVisible(false);
        if (moved) save(result);
        else requestLayout();
    }

    private ScrollPane scroller() {
        for (Node n = getParent(); n != null; n = n.getParent()) if (n instanceof ScrollPane s) return s;
        return null;
    }

    /** Rahmen um ein Widget mit Griff zum Verschieben, Vergroessern und Entfernen. */
    private final class Frame extends StackPane {
        private final HomeWidget widget;
        private final Tile tile;
        private final Region handle = new Region();
        private final Region corner = new Region();
        private final HBox controls;
        private double grabX;
        private double grabY;
        private double mouseX;
        private double mouseY;
        private TranslateTransition motion;
        private final AnimationTimer edgeScroll = new AnimationTimer() {
            @Override
            public void handle(long now) { scrollAtEdge(); }
        };

        Frame(HomeWidget widget, Tile tile) {
            this.widget = widget;
            this.tile = tile;
            getStyleClass().add("widget");
            Region content = widget.create().apply(app);
            content.setMinSize(0, 0);
            content.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
            javafx.scene.shape.Rectangle clip = new javafx.scene.shape.Rectangle();
            clip.widthProperty().bind(content.widthProperty());
            clip.heightProperty().bind(content.heightProperty());
            clip.setArcWidth(8); // doppelter Innenradius: 5 aus dem Stylesheet minus 1 Rahmen
            clip.setArcHeight(8);
            content.setClip(clip);

            handle.getStyleClass().add("widget-handle");
            handle.setCursor(Cursor.OPEN_HAND);
            corner.getStyleClass().add("widget-corner");
            corner.setCursor(Cursor.SE_RESIZE);
            corner.setMaxSize(22, 22);
            setAlignment(corner, Pos.BOTTOM_RIGHT);
            Button remove = Ui.iconButton("fth-x", "Remove", () -> Dashboard.this.remove(widget.id()));
            controls = new HBox(remove);
            controls.getStyleClass().add("widget-controls");
            controls.setMaxSize(USE_PREF_SIZE, USE_PREF_SIZE);
            setAlignment(controls, Pos.TOP_RIGHT);
            getChildren().addAll(content, handle, controls, corner);

            handle.setAccessibleText(widget.title() + ": arrow keys move it, with Shift they resize it");
            handle.setOnMousePressed(e -> {
                handle.requestFocus();
                grabX = e.getX();
                grabY = e.getY();
                dragged = this;
                if (motion != null) motion.stop();
                toFront();
                getStyleClass().add("dragging");
                startDrag(this);
            });
            handle.setOnMouseDragged(e -> {
                track(e);
                follow();
                edgeScroll.start();
            });
            handle.setOnMouseReleased(e -> {
                edgeScroll.stop();
                dragged = null;
                getStyleClass().remove("dragging");
                glide(getTranslateX(), getTranslateY());
                endDrag();
            });
            handle.setOnKeyPressed(this::moveByKey);
            corner.setOnMousePressed(e -> {
                toFront();
                startDrag(this);
            });
            corner.setOnMouseDragged(e -> {
                track(e);
                stretch();
            });
            corner.setOnMouseReleased(e -> endDrag());
            updateControls();
        }

        private Slot slot() { return slots.get(frames.indexOf(this)); }

        private void track(MouseEvent e) {
            mouseX = e.getSceneX();
            mouseY = e.getSceneY();
        }

        /** Das Widget haengt an der Maus, sein Platz ist das naechste Feld. */
        private void follow() {
            var p = Dashboard.this.sceneToLocal(mouseX, mouseY);
            double x = p.getX() - grabX;
            double y = p.getY() - grabY;
            setTranslateX(x - getLayoutX());
            setTranslateY(y - getLayoutY());
            int lowest = before.stream().mapToInt(Slot::bottom).max().orElse(0);
            Slot s = slot();
            preview(this, new Slot(clamp((int) Math.round(x / (columnWidth + GAP)), 0, columns - s.width()),
                    clamp((int) Math.round(y / (ROW + GAP)), 0, lowest), s.width(), s.height()));
        }

        private void stretch() {
            var p = Dashboard.this.sceneToLocal(mouseX, mouseY);
            preview(this, sized((int) Math.round((p.getX() - getLayoutX() + GAP) / (columnWidth + GAP)),
                    (int) Math.round((p.getY() - getLayoutY() + GAP) / (ROW + GAP))));
        }

        private Slot sized(int width, int height) {
            Slot s = slot();
            int widest = columns - s.column();
            return new Slot(s.column(), s.row(), clamp(width, Math.min(widget.minWidth(), widest), widest),
                    clamp(height, widget.minHeight(), MAX_HEIGHT));
        }

        private void scrollAtEdge() {
            ScrollPane pane = scroller();
            if (pane == null) return;
            Bounds view = pane.localToScene(pane.getLayoutBounds());
            double hidden = pane.getContent().getLayoutBounds().getHeight() - pane.getViewportBounds().getHeight();
            double over = mouseY < view.getMinY() + SCROLL_EDGE ? mouseY - view.getMinY() - SCROLL_EDGE
                    : mouseY > view.getMaxY() - SCROLL_EDGE ? mouseY - view.getMaxY() + SCROLL_EDGE : 0;
            if (over == 0 || hidden <= 0) return;
            pane.setVvalue(Math.max(0, Math.min(1, pane.getVvalue() + over * 0.2 / hidden)));
            follow();
        }

        private void moveByKey(KeyEvent e) {
            int dx = switch (e.getCode()) {
                case LEFT -> -1;
                case RIGHT -> 1;
                default -> 0;
            };
            int dy = switch (e.getCode()) {
                case UP -> -1;
                case DOWN -> 1;
                default -> 0;
            };
            if (dx == 0 && dy == 0) return;
            e.consume();
            Slot s = slot();
            Slot target = e.isShiftDown() ? sized(s.width() + dx, s.height() + dy)
                    : new Slot(clamp(s.column() + dx, 0, columns - s.width()), Math.max(0, s.row() + dy), s.width(), s.height());
            if (!target.equals(s)) put(this, target);
        }

        private void glide(double fromX, double fromY) {
            if (motion != null) motion.stop();
            if (!Ui.animations()) {
                setTranslateX(0);
                setTranslateY(0);
                return;
            }
            motion = new TranslateTransition(Duration.millis(200), this);
            motion.setFromX(fromX);
            motion.setFromY(fromY);
            motion.setToX(0);
            motion.setToY(0);
            motion.setInterpolator(Interpolator.SPLINE(0.2, 0.8, 0.2, 1));
            motion.play();
        }

        private void updateControls() {
            for (Region r : new Region[]{handle, corner, controls}) r.setVisible(editing);
            handle.setFocusTraversable(editing);
            getStyleClass().remove("editing");
            if (editing) getStyleClass().add("editing");
        }
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
