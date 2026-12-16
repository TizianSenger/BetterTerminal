package dev.nox.viewer;

import dev.nox.core.Async;
import dev.nox.files.FileTypes;
import dev.nox.ui.NoxTab;
import dev.nox.ui.Ui;
import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.shape.Rectangle;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** Bildbetrachter: Mausrad zoomt, Ziehen verschiebt, Pfeiltasten blaettern durch den Ordner. */
public final class ImageTab extends NoxTab {
    private final ImageView view = new ImageView();
    private final Pane stage = new Pane(view);
    private final BorderPane root = new BorderPane(stage);
    private final Label info = Ui.label("", "muted");
    private Path file;
    private double zoom = 1;
    private double angle;
    private boolean fit = true;
    private double dragX;
    private double dragY;

    public ImageTab(Path file) {
        super(file.getFileName().toString(), "fth-image");
        view.setPreserveRatio(true);
        view.setManaged(false);
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(stage.widthProperty());
        clip.heightProperty().bind(stage.heightProperty());
        stage.setClip(clip);
        stage.setFocusTraversable(true);
        root.getStyleClass().add("viewer");

        HBox bar = new HBox(4,
                Ui.iconButton("fth-chevron-left", "Vorheriges Bild (←)", () -> step(-1)),
                Ui.iconButton("fth-chevron-right", "Nächstes Bild (→)", () -> step(1)),
                info, Ui.spacer(),
                Ui.iconButton("fth-zoom-out", "Verkleinern (−)", () -> zoomCentered(1 / 1.25)),
                Ui.iconButton("fth-zoom-in", "Vergrößern (+)", () -> zoomCentered(1.25)),
                Ui.iconButton("fth-maximize", "Einpassen (0)", this::fitToWindow),
                Ui.button("1:1", null, this::actualSize, "flat"),
                Ui.iconButton("fth-rotate-cw", "Drehen (R)", this::rotate));
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("viewer-bar");
        root.setBottom(bar);

        stage.widthProperty().addListener((o, a, b) -> keepFitted());
        stage.heightProperty().addListener((o, a, b) -> keepFitted());
        stage.setOnScroll(e -> zoomBy(e.getDeltaY() > 0 ? 1.15 : 1 / 1.15, e.getX(), e.getY()));
        stage.setOnMousePressed(e -> {
            stage.requestFocus();
            dragX = e.getX() - view.getX();
            dragY = e.getY() - view.getY();
            if (e.getClickCount() == 2) {
                if (fit) actualSize();
                else fitToWindow();
            }
        });
        stage.setOnMouseDragged(e -> {
            fit = false;
            view.setX(e.getX() - dragX);
            view.setY(e.getY() - dragY);
        });
        stage.setOnKeyPressed(this::onKey);
        load(file);
    }

    private void onKey(KeyEvent e) {
        switch (e.getCode()) {
            case LEFT -> step(-1);
            case RIGHT -> step(1);
            case PLUS, ADD -> zoomCentered(1.25);
            case MINUS, SUBTRACT -> zoomCentered(1 / 1.25);
            case DIGIT0, NUMPAD0 -> fitToWindow();
            case R -> rotate();
            default -> {
                return;
            }
        }
        e.consume();
    }

    private void load(Path f) {
        file = f;
        titleProperty().set(f.getFileName().toString());
        tooltipProperty().set(f.toString());
        Async.run(() -> read(f), img -> {
            if (!f.equals(file)) return;
            view.setImage(img);
            angle = 0;
            view.setRotate(0);
            fitToWindow();
            Ui.reveal(view, 0, 0);
        }, t -> {
            view.setImage(null);
            info.setText("Bild kann nicht gelesen werden: " + f.getFileName());
        });
    }

    private static Image read(Path f) throws IOException {
        if (FileTypes.extension(f).equals("webp")) {
            BufferedImage b = ImageIO.read(f.toFile());
            if (b == null) throw new IOException("Unbekanntes Bildformat");
            return SwingFXUtils.toFXImage(b, null);
        }
        try (InputStream in = Files.newInputStream(f)) {
            Image i = new Image(in);
            if (i.isError()) throw new IOException(i.getException());
            return i;
        }
    }

    private void keepFitted() {
        if (fit) fitToWindow();
    }

    private void fitToWindow() {
        if (view.getImage() == null || stage.getWidth() <= 0) return;
        fit = true;
        boolean sideways = angle % 180 != 0;
        double w = sideways ? view.getImage().getHeight() : view.getImage().getWidth();
        double h = sideways ? view.getImage().getWidth() : view.getImage().getHeight();
        zoom = Math.max(0.01, Math.min(1, Math.min((stage.getWidth() - 32) / w, (stage.getHeight() - 32) / h)));
        centerImage();
    }

    private void actualSize() {
        if (view.getImage() == null) return;
        fit = false;
        zoom = 1;
        centerImage();
    }

    private void centerImage() {
        applyZoom();
        view.setX((stage.getWidth() - view.getFitWidth()) / 2);
        view.setY((stage.getHeight() - view.getFitHeight()) / 2);
    }

    private void applyZoom() {
        Image i = view.getImage();
        view.setFitWidth(i.getWidth() * zoom);
        view.setFitHeight(i.getHeight() * zoom);
        view.setSmooth(zoom < 4); // stark vergroessert: einzelne Pixel scharf zeigen
        info.setText((int) i.getWidth() + " × " + (int) i.getHeight() + "   ·   " + Math.round(zoom * 100) + " %");
    }

    private void zoomCentered(double factor) {
        zoomBy(factor, stage.getWidth() / 2, stage.getHeight() / 2);
    }

    /** Zoomt so, dass der Punkt (x, y) stehen bleibt. */
    private void zoomBy(double factor, double x, double y) {
        if (view.getImage() == null) return;
        double next = Math.max(0.02, Math.min(40, zoom * factor));
        double f = next / zoom;
        double nx = x - (x - view.getX()) * f;
        double ny = y - (y - view.getY()) * f;
        fit = false;
        zoom = next;
        applyZoom();
        view.setX(nx);
        view.setY(ny);
    }

    private void rotate() {
        angle = (angle + 90) % 360;
        view.setRotate(angle);
        fitToWindow();
    }

    private void step(int by) {
        Path current = file;
        Async.run(() -> {
            try (Stream<Path> s = Files.list(current.getParent())) {
                List<Path> images = s.filter(FileTypes::isImage)
                        .sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase())).toList();
                return images.isEmpty() ? current : images.get(Math.floorMod(images.indexOf(current) + by, images.size()));
            }
        }, next -> {
            if (!next.equals(current)) load(next);
        });
    }

    @Override
    public Node content() { return root; }

    @Override
    public String key() { return "file:" + file; }

    @Override
    public Optional<Path> directory() { return Optional.ofNullable(file.getParent()); }

    @Override
    public void onShown() { stage.requestFocus(); }
}
