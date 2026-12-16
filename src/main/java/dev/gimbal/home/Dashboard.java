package dev.gimbal.home;

import dev.gimbal.core.Settings;
import dev.gimbal.core.Settings.Tile;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.HomeWidget;
import dev.gimbal.ui.Ui;
import javafx.animation.Interpolator;
import javafx.animation.TranslateTransition;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Raster der Startseite. Gespeichert werden nur Reihenfolge und Groesse, keine festen Plaetze. Deshalb
 * ordnet es sich bei jeder Fensterbreite neu, ohne Luecken oder Ueberlappungen.
 */
final class Dashboard extends Pane {
    static final double GAP = 10;
    private static final double ROW = 104;
    private static final double MIN_COLUMN = 150;
    private static final int MAX_COLUMNS = 12;
    private static final int MAX_HEIGHT = 6;

    record Slot(int column, int row, int width, int height) {}

    private final AppContext app;
    private final Runnable onChanged;
    private final List<Frame> frames = new ArrayList<>();
    private Map<Frame, Slot> slots = new HashMap<>();
    private int columns = 1;
    private double columnWidth = MIN_COLUMN;
    private boolean editing;
    private boolean animate;
    private Frame dragged;

    Dashboard(AppContext app, Runnable onChanged) {
        this.app = app;
        this.onChanged = onChanged;
        getStyleClass().add("dashboard");
        for (Tile t : tiles()) find(t.id).ifPresent(w -> frames.add(new Frame(w, t)));
        getChildren().setAll(frames);
    }

    private List<Tile> tiles() {
        Settings.Home home = app.prefs().home;
        if (home.tiles == null) home.tiles = standard();
        return home.tiles;
    }

    private List<Tile> standard() {
        return new ArrayList<>(List.of(new Tile("weather", 4, 2), new Tile("clock", 2, 2), new Tile("week", 4, 2),
                new Tile("terminals", 2, 2), new Tile("repos", 4, 2), new Tile("folders", 2, 2), new Tile("todo", 2, 3),
                new Tile("notes", 2, 3), new Tile("system", 2, 2)));
    }

    private java.util.Optional<HomeWidget> find(String id) {
        return app.homeWidgets.stream().filter(w -> w.id().equals(id)).findFirst();
    }

    // ---------------------------------------------------------------- Bearbeiten

    void setEditing(boolean on) {
        editing = on;
        frames.forEach(Frame::updateControls);
    }

    boolean contains(String id) {
        return frames.stream().anyMatch(f -> f.widget.id().equals(id));
    }

    void add(HomeWidget w) {
        Tile t = new Tile(w.id(), w.width(), w.height());
        Frame f = new Frame(w, t);
        frames.add(f);
        getChildren().add(f);
        f.updateControls();
        changed();
        Ui.reveal(f, 10, 0);
    }

    void remove(String id) {
        frames.removeIf(f -> {
            if (!f.widget.id().equals(id)) return false;
            getChildren().remove(f);
            return true;
        });
        changed();
    }

    void reset() {
        app.settings.update(s -> s.home.tiles = null);
    }

    private void changed() {
        List<Tile> now = frames.stream().map(f -> f.tile).toList();
        app.settings.updateQuietly(s -> s.home.tiles = new ArrayList<>(now));
        relayout();
        onChanged.run();
    }

    private void relayout() {
        animate = true;
        requestLayout();
    }

    // ---------------------------------------------------------------- Anordnung

    /** Setzt jedes Feld an die erste freie Stelle, zeilenweise von links oben. */
    static List<Slot> place(List<Tile> tiles, int columns) {
        List<boolean[]> used = new ArrayList<>();
        List<Slot> result = new ArrayList<>();
        for (Tile t : tiles) {
            int w = Math.max(1, Math.min(t.width, columns));
            int h = Math.max(1, t.height);
            search:
            for (int row = 0; ; row++) {
                for (int col = 0; col + w <= columns; col++) {
                    if (!free(used, col, row, w, h, columns)) continue;
                    for (int y = row; y < row + h; y++) for (int x = col; x < col + w; x++) used.get(y)[x] = true;
                    result.add(new Slot(col, row, w, h));
                    break search;
                }
            }
        }
        return result;
    }

    private static boolean free(List<boolean[]> used, int col, int row, int w, int h, int columns) {
        while (used.size() < row + h) used.add(new boolean[columns]);
        for (int y = row; y < row + h; y++) for (int x = col; x < col + w; x++) if (used.get(y)[x]) return false;
        return true;
    }

    /** Ab zwei Spalten immer gerade: Die meisten Widgets sind zwei oder vier breit, eine einzelne bliebe leer. */
    static int columnsFor(double width) {
        int fit = Math.max(1, Math.min(MAX_COLUMNS, (int) ((width + GAP) / (MIN_COLUMN + GAP))));
        return fit > 1 ? fit - fit % 2 : fit;
    }

    private Map<Frame, Slot> arrange(int cols) {
        List<Slot> placed = place(frames.stream().map(f -> f.tile).toList(), cols);
        Map<Frame, Slot> map = new HashMap<>();
        for (int i = 0; i < frames.size(); i++) map.put(frames.get(i), placed.get(i));
        return map;
    }

    @Override
    public javafx.geometry.Orientation getContentBias() {
        return javafx.geometry.Orientation.HORIZONTAL;
    }

    @Override
    protected double computePrefHeight(double width) {
        int rows = arrange(columnsFor(width < 0 ? getWidth() : width)).values().stream()
                .mapToInt(s -> s.row + s.height).max().orElse(1);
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
        columns = columnsFor(getWidth());
        columnWidth = (getWidth() - GAP * (columns - 1)) / columns;
        slots = arrange(columns);
        for (Frame f : frames) {
            Slot s = slots.get(f);
            double x = Math.round(s.column * (columnWidth + GAP));
            double y = s.row * (ROW + GAP);
            double w = Math.round(s.width * columnWidth + (s.width - 1) * GAP);
            double h = s.height * ROW + (s.height - 1) * GAP;
            double oldX = f.getLayoutX() + f.getTranslateX();
            double oldY = f.getLayoutY() + f.getTranslateY();
            f.resizeRelocate(x, y, w, h);
            if (f == dragged) {
                f.setTranslateX(oldX - f.getLayoutX());
                f.setTranslateY(oldY - f.getLayoutY());
            } else if (animate && Ui.animations() && (Double.compare(oldX, x) != 0 || Double.compare(oldY, y) != 0)) {
                f.glide(oldX - x, oldY - y);
            }
        }
        animate = false;
    }

    /** Beim Ziehen: an die Stelle des Feldes ruecken, ueber dem die Maus steht. */
    private void moveTo(Frame f, double x, double y) {
        for (Frame other : frames) {
            if (other == f) continue;
            boolean over = x >= other.getLayoutX() && x <= other.getLayoutX() + other.getWidth()
                    && y >= other.getLayoutY() && y <= other.getLayoutY() + other.getHeight();
            if (!over) continue;
            int from = frames.indexOf(f);
            int to = frames.indexOf(other);
            // Erst tauschen, wenn die Mitte erreicht ist, sonst springen ungleich grosse Felder hin und her.
            boolean forward = to > from;
            double mx = other.getLayoutX() + other.getWidth() / 2;
            double my = other.getLayoutY() + other.getHeight() / 2;
            boolean sameRow = slots.get(other).row == slots.get(f).row;
            boolean passed;
            if (sameRow) passed = forward ? x > mx : x < mx;
            else passed = forward ? y > my || x > mx : y < my || x < mx;
            if (!passed) return;
            frames.remove(f);
            frames.add(to, f);
            relayout();
            return;
        }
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
        private TranslateTransition motion;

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
            });
            handle.setOnMouseDragged(this::drag);
            handle.setOnMouseReleased(e -> {
                dragged = null;
                getStyleClass().remove("dragging");
                glide(getTranslateX(), getTranslateY());
                changed();
            });
            handle.setOnKeyPressed(e -> {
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
                if (e.isShiftDown()) {
                    resizeTile(tile.width + dx, tile.height + dy);
                } else {
                    int i = frames.indexOf(this);
                    int to = Math.max(0, Math.min(frames.size() - 1, i + dx + dy));
                    frames.remove(this);
                    frames.add(to, this);
                }
                changed();
            });
            corner.setOnMouseDragged(e -> {
                var p = Dashboard.this.sceneToLocal(e.getSceneX(), e.getSceneY());
                int w = (int) Math.round((p.getX() - getLayoutX() + GAP) / (columnWidth + GAP));
                int h = (int) Math.round((p.getY() - getLayoutY() + GAP) / (ROW + GAP));
                if (resizeTile(w, h)) relayout();
            });
            corner.setOnMouseReleased(e -> changed());
            updateControls();
        }

        private boolean resizeTile(int w, int h) {
            int nw = Math.max(Math.min(widget.minWidth(), columns), Math.min(w, columns));
            int nh = Math.max(widget.minHeight(), Math.min(h, MAX_HEIGHT));
            if (nw == tile.width && nh == tile.height) return false;
            tile.width = nw;
            tile.height = nh;
            return true;
        }

        private void drag(MouseEvent e) {
            var p = Dashboard.this.sceneToLocal(e.getSceneX(), e.getSceneY());
            setTranslateX(p.getX() - grabX - getLayoutX());
            setTranslateY(p.getY() - grabY - getLayoutY());
            moveTo(this, p.getX(), p.getY());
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
}
