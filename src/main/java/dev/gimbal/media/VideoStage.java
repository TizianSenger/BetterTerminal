package dev.gimbal.media;

import dev.gimbal.media.ImageOps.Box;
import dev.gimbal.ui.Surface;
import dev.gimbal.core.Async;
import dev.gimbal.ui.Ui;
import javafx.animation.AnimationTimer;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.ReadOnlyDoubleWrapper;
import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.SnapshotParameters;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Scale;
import javafx.util.Duration;

import java.awt.image.BufferedImage;
import java.util.List;
import java.util.function.Consumer;

/**
 * Das Video, eingepasst und gedreht, mit dem Rahmen zum Zuschneiden. Bildpunkte zaehlen immer im ungedrehten Original,
 * auch wenn die Vorschau kleiner ist.
 */
final class VideoStage extends Pane implements Surface {
    private static final double MARGIN = 16;
    private static final double REACH = 8;
    /** So breit wird ein Bild hoechstens fuer die Vorschau der Farben gerechnet; mehr schafft es nicht fluessig. */
    private static final double GRADED = 960;
    /** Nach einem Sprung kommt das neue Bild erst etwas spaeter an; so lange wird weiter nachgesehen. */
    private static final long SETTLE_NANOS = 900_000_000L;

    private final MediaView view;
    private final double width;
    private final double height;
    private final Consumer<Box> cropped;
    private final ImageOverlay overlay;
    private final ReadOnlyDoubleWrapper zoom = new ReadOnlyDoubleWrapper(1);
    private int turns;
    private boolean cropping;
    private double ratio;
    private CropBox crop;
    private CropBox.Grip grip;
    private Point2D from;

    /** Das Bild mit Look und Farben, ueber dem echten. JavaFX kann beim Abspielen selbst keine Farbtabelle anwenden. */
    private final ImageView graded = new ImageView();
    private final Pane titles = new Pane();
    /** Platzhalter fuer jedes Bild im Bild: wo es liegt und wie gross es ist, mit seinem Namen. */
    private final Pane insets = new Pane();
    private List<VideoEdit.Inset> shownInsets = List.of();
    private final Rectangle dark = new Rectangle();
    private Style style = Style.NONE;
    private AreaHandles areas;
    private TitleMover mover;
    private Title held;
    private Title heldFrom;
    private boolean heldMoved;
    private final CompareSlider split = new CompareSlider(this::visible, this::placeSplit);
    private final Rectangle after = new Rectangle();
    private Consumer<int[][]> watcher;
    private boolean comparing;
    private boolean grading;
    private Duration seen = Duration.ZERO;
    private long until;
    private List<Shown> shownTitles = List.of();
    private double titlesWidth;
    private boolean detached;
    private final AnimationTimer frames = new AnimationTimer() {
        @Override
        public void handle(long now) {
            frame(now);
        }
    };

    /** Ein Text, wie er in diesem Moment steht. */
    record Shown(Title title, Title.Pose pose) {}

    /** Was geschieht, wenn der Nutzer einen Text im Bild anfasst. */
    interface TitleMover {
        void pick(Title t);

        void move(Title old, Title next, boolean amend);
    }

    /** @param cropped der Nutzer hat einen neuen Rahmen gezogen */
    VideoStage(MediaPlayer player, double width, double height, Consumer<Box> cropped) {
        this.width = width;
        this.height = height;
        this.cropped = cropped;
        view = new MediaView(player);
        view.setPreserveRatio(false);
        view.setManaged(false);
        for (Node n : new Node[]{graded, insets, titles, dark}) {
            n.setManaged(false);
            n.setMouseTransparent(true);
        }
        dark.setOpacity(0);
        getChildren().addAll(view, graded, insets, titles, dark);
        overlay = new ImageOverlay(this);
        overlay(split.layer());
        Ui.whileShown(this, () -> {
            frames.start();
            return frames::stop;
        });
        getStyleClass().add("video-stage");
        setMinSize(0, 0);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);
        setOnMousePressed(this::pressed);
        setOnMouseDragged(this::dragged);
        setOnMouseReleased(e -> released());
    }

    @Override
    protected void layoutChildren() {
        boolean sideways = sideways();
        double w = sideways ? height : width;
        double h = sideways ? width : height;
        zoom.set(Math.max(0.01, Math.min(1, Math.min((getWidth() - MARGIN) / w, (getHeight() - MARGIN) / h))));
        view.setFitWidth(width * zoom.get());
        view.setFitHeight(height * zoom.get());
        view.setRotate(turns * 90.0);
        view.relocate((getWidth() - width * zoom.get()) / 2, (getHeight() - height * zoom.get()) / 2);
        Bounds shown = visible();
        graded.relocate(shown.getMinX(), shown.getMinY());
        graded.setFitWidth(shown.getWidth());
        graded.setFitHeight(shown.getHeight());
        titles.relocate(shown.getMinX(), shown.getMinY());
        insets.relocate(shown.getMinX(), shown.getMinY());
        drawInsets();
        dark.setX(shown.getMinX());
        dark.setY(shown.getMinY());
        dark.setWidth(shown.getWidth());
        dark.setHeight(shown.getHeight());
        if (Math.abs(titlesWidth - shown.getWidth()) > 0.5) drawTitles();
        placeSplit();
        settle();
        draw();
        if (areas != null) areas.draw();
    }

    /** Was vom Video uebrig bleibt, also der Rahmen oder alles, wie es auf dem Schirm liegt. */
    private Bounds visible() {
        double x = crop == null ? 0 : crop.toBox().x();
        double y = crop == null ? 0 : crop.toBox().y();
        Point2D a = toStage(x, y);
        Point2D b = toStage(crop == null ? width : x + crop.toBox().width(), crop == null ? height : y + crop.toBox().height());
        return new BoundingBox(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.abs(a.getX() - b.getX()), Math.abs(a.getY() - b.getY()));
    }

    // ---------------------------------------------------------------- Farben, Titel, Blenden

    void setStyle(Style next) {
        if (next.equals(style)) return;
        style = next;
        settle();
    }

    AreaHandles setAreas(AreaHandles.Subject subject) {
        areas = new AreaHandles(this::visible, subject);
        overlay(areas.layer());
        return areas;
    }

    /** @param next null = Texte lassen sich gerade nicht anfassen */
    void setTitleMover(TitleMover next) {
        mover = next;
    }

    /** Vorher und nachher mit einem Schieber dazwischen. */
    void setSplit(boolean on) {
        split.show(on, null);
        placeSplit();
    }

    boolean split() {
        return split.on();
    }

    private void placeSplit() {
        split.place();
        if (!split.on()) {
            graded.setClip(null);
            return;
        }
        Bounds b = visible();
        after.setX(b.getWidth() * split.part());
        after.setWidth(b.getWidth());
        after.setHeight(b.getHeight());
        graded.setClip(after);
    }

    /** Bekommt die Verteilung der Helligkeit jedes gezeigten Bildes; null = niemand sieht hin. */
    void setWatcher(Consumer<int[][]> next) {
        watcher = next;
        settle();
    }

    /** @param on zeigt das Original ohne Farben, Titel und Blenden */
    void compare(boolean on) {
        comparing = on;
        titles.setVisible(!on);
        dark.setVisible(!on);
        graded.setVisible(!on && !style.none());
        settle();
    }

    /** @param opacity 0 = nichts, 1 = schwarz */
    void setDark(double opacity) {
        dark.setOpacity(opacity);
    }

    /** Die Bilder im Bild an dieser Stelle; in der Vorschau als Rahmen mit Namen, gerechnet wird erst beim Speichern. */
    void setInsets(List<VideoEdit.Inset> next) {
        if (next.equals(shownInsets)) return;
        shownInsets = List.copyOf(next);
        drawInsets();
    }

    private void drawInsets() {
        insets.getChildren().clear();
        Bounds b = visible();
        for (VideoEdit.Inset i : shownInsets) {
            double w = b.getWidth() * i.width();
            double h = w * 9 / 16;
            double m = b.getWidth() * 0.03;
            javafx.scene.control.Label frame = new javafx.scene.control.Label(dev.gimbal.core.Texts.name(i.file()));
            frame.getStyleClass().add("video-inset");
            frame.setMinSize(w, h);
            frame.setMaxSize(w, h);
            frame.resizeRelocate(i.corner() % 2 == 0 ? m : b.getWidth() - w - m, i.corner() < 2 ? m : b.getHeight() - h - m, w, h);
            insets.getChildren().add(frame);
        }
    }

    void setTitles(List<Shown> next) {
        boolean same = next.stream().map(Shown::title).toList().equals(shownTitles.stream().map(Shown::title).toList());
        shownTitles = List.copyOf(next);
        if (same) poseTitles();
        else drawTitles();
    }

    private void poseTitles() {
        Bounds b = visible();
        for (int i = 0; i < titles.getChildren().size() && i < shownTitles.size(); i++) {
            Title.Pose pose = shownTitles.get(i).pose();
            Node n = titles.getChildren().get(i);
            n.setOpacity(pose.opacity());
            n.setTranslateX(pose.left() * b.getWidth());
            n.setTranslateY(pose.down() * b.getHeight());
        }
    }

    private void drawTitles() {
        titles.getChildren().clear();
        Bounds b = visible();
        titlesWidth = b.getWidth();
        if (b.getWidth() < 2 || b.getHeight() < 2) return;
        for (Shown s : shownTitles) {
            titles.getChildren().add(new ImageView(SwingFXUtils.toFXImage(s.title().layer((int) Math.round(b.getWidth()), (int) Math.round(b.getHeight())), null)));
        }
        poseTitles();
    }

    private void settle() {
        until = System.nanoTime() + SETTLE_NANOS;
    }

    /** Nimmt das gerade gezeigte Bild auf und legt es mit den neuen Farben darueber; hoechstens eins gleichzeitig. */
    /** Vor dem Freigeben des Players: Ab jetzt fragt die Ansicht ihn nicht mehr nach der Zeit. Sein Status sagt das erst spaeter. */
    void detach() {
        detached = true;
        frames.stop();
    }

    private void frame(long now) {
        // Nach dem Speichern ist der Player schon freigegeben, die Ansicht aber noch kurz zu sehen
        javafx.scene.media.MediaPlayer player = view.getMediaPlayer();
        if (detached || player == null || player.getStatus() == javafx.scene.media.MediaPlayer.Status.DISPOSED) return;
        Duration at = player.getCurrentTime();
        if (!at.equals(seen)) settle();
        seen = at;
        graded.setVisible(!comparing && !style.none() && graded.getImage() != null);
        if (grading || comparing || now > until || style.none() && watcher == null) return;
        Bounds b = visible();
        double scale = Math.min(1, GRADED / b.getWidth());
        if (b.getWidth() * scale < 2 || b.getHeight() * scale < 2) return;
        SnapshotParameters how = new SnapshotParameters();
        how.setTransform(new Scale(scale, scale));
        how.setViewport(new Rectangle2D(b.getMinX() * scale, b.getMinY() * scale, b.getWidth() * scale, b.getHeight() * scale));
        Image plain = view.snapshot(how, null);
        Style wanted = style;
        grading = true;
        Async.run(() -> {
            BufferedImage done = Develop.apply(SwingFXUtils.fromFXImage(plain, null), wanted);
            return new Frame(SwingFXUtils.toFXImage(done, null), Develop.histogram(done));
        }, f -> {
            grading = false;
            graded.setImage(f.image());
            if (watcher != null) watcher.accept(f.histogram());
            if (!wanted.equals(style)) settle();
        }, t -> grading = false);
    }

    private record Frame(Image image, int[][] histogram) {}

    void show(Box box, int quarterTurns) {
        turns = quarterTurns;
        crop = box == null ? null : new CropBox(box.x(), box.y(), box.width(), box.height());
        requestLayout();
    }

    private boolean sideways() {
        return turns == 1 || turns == 3;
    }

    void setCropping(boolean on) {
        cropping = on;
        setCursor(on ? Cursor.CROSSHAIR : Cursor.DEFAULT);
    }

    /** @param wanted Breite durch Hoehe, wie man es sieht; 0 = frei */
    void setRatio(double wanted) {
        ratio = sideways() && wanted > 0 ? 1 / wanted : wanted;
        if (wanted > 0) cropped.accept(CropBox.centered(width, height, ratio).toBox());
    }

    private void draw() {
        overlay.clear();
        if (crop != null) overlay.crop(crop, width, height);
    }

    private Title titleAt(double x, double y) {
        if (mover == null) return null;
        Bounds b = visible();
        for (int i = shownTitles.size() - 1; i >= 0; i--) {
            Title t = shownTitles.get(i).title();
            if (t.bounds((int) b.getWidth(), (int) b.getHeight()).contains(x - b.getMinX(), y - b.getMinY())) return t;
        }
        return null;
    }

    private void pressed(MouseEvent e) {
        if (areas != null && areas.active()) {
            areas.pressed(e.getX(), e.getY());
            return;
        }
        held = cropping ? null : titleAt(e.getX(), e.getY());
        if (held != null) {
            heldFrom = held;
            heldMoved = false;
            from = new Point2D(e.getX(), e.getY());
            mover.pick(held);
            return;
        }
        if (!cropping) return;
        from = toImage(e.getX(), e.getY());
        grip = crop == null ? null : crop.gripAt(from.getX(), from.getY(), REACH / zoom.get());
    }

    private void dragged(MouseEvent e) {
        if (areas != null && areas.active()) {
            areas.dragged(e.getX(), e.getY());
            return;
        }
        if (from == null) return;
        if (held != null) {
            Bounds b = visible();
            Title next = heldFrom.dragged((e.getX() - from.getX()) / b.getWidth(), (e.getY() - from.getY()) / b.getHeight(), (int) b.getWidth(), (int) b.getHeight());
            mover.move(held, next, heldMoved);
            held = next;
            heldMoved = true;
            return;
        }
        Point2D p = toImage(e.getX(), e.getY());
        if (grip == null) {
            crop = CropBox.between(from.getX(), from.getY(), p.getX(), p.getY(), ratio, width, height);
        } else {
            crop = crop.drag(grip, p.getX() - from.getX(), p.getY() - from.getY(), ratio, width, height);
            from = p;
        }
        draw();
    }

    private void released() {
        if (areas != null) areas.released();
        if (from == null) return;
        from = null;
        if (held != null) {
            held = null;
            return;
        }
        if (crop != null) cropped.accept(crop.toBox());
    }

    @Override
    public Point2D toStage(double x, double y) {
        Point2D p = turn(x - width / 2, y - height / 2, turns);
        return new Point2D(getWidth() / 2 + p.getX() * zoom.get(), getHeight() / 2 + p.getY() * zoom.get());
    }

    @Override
    public Point2D toImage(double x, double y) {
        Point2D p = turn((x - getWidth() / 2) / zoom.get(), (y - getHeight() / 2) / zoom.get(), 4 - turns);
        return new Point2D(p.getX() + width / 2, p.getY() + height / 2);
    }

    private static Point2D turn(double x, double y, int quarters) {
        return switch (quarters % 4) {
            case 1 -> new Point2D(-y, x);
            case 2 -> new Point2D(-x, -y);
            case 3 -> new Point2D(y, -x);
            default -> new Point2D(x, y);
        };
    }

    @Override
    public ReadOnlyDoubleProperty zoomProperty() {
        return zoom.getReadOnlyProperty();
    }

    @Override
    public void overlay(Node node) {
        node.setManaged(false);
        getChildren().add(node);
    }
}
