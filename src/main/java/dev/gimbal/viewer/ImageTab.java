package dev.gimbal.viewer;

import dev.gimbal.core.Texts;
import dev.gimbal.core.Async;
import dev.gimbal.core.FileStamp;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.media.ConvertDialog;
import dev.gimbal.media.Ffmpeg;
import dev.gimbal.media.ImageEditor;
import dev.gimbal.media.ImageOps;
import dev.gimbal.media.Pictures;
import dev.gimbal.raw.RawPhoto;
import dev.gimbal.ui.ImageStage;
import dev.gimbal.ui.MediaCommands;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.control.Button;
import dev.gimbal.files.FileTypes;
import dev.gimbal.ui.FileTab;
import dev.gimbal.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;

/** Bildbetrachter: Mausrad zoomt, Ziehen verschiebt, Pfeiltasten blaettern durch den Ordner. "Edit" bearbeitet das Bild. */
public final class ImageTab extends FileTab implements MediaCommands.Target {
    private final ImageStage stage = new ImageStage();
    private final BorderPane root = new BorderPane(stage);
    private final Label info = Ui.label("", "muted");
    private final HBox bar;
    private final Filmstrip strip = new Filmstrip(this::choose);
    /** Was unter dem Bild steht, solange nicht bearbeitet wird. */
    private final VBox below = new VBox(strip);
    private boolean stripWanted = true;
    /** Solange bearbeitet wird; sonst null. */
    private ImageEditor editor;
    private boolean opening;

    private final AppContext app;
    private final Button editAsText;
    /** Stand der gezeigten Datei; null, solange sie nicht geladen ist. */
    private FileStamp stamp;
    private boolean checking;

    public ImageTab(AppContext app, Path file) {
        super(file, "fth-image");
        this.app = app;
        root.getStyleClass().add("viewer");

        bar = new HBox(4,
                Ui.iconButton("fth-chevron-left", "Previous image (←)", () -> step(-1)),
                Ui.iconButton("fth-chevron-right", "Next image (→)", () -> step(1)),
                info, Ui.spacer(),
                Ui.iconButton("fth-film", "Show or hide the other images in this folder (T)", this::toggleStrip),
                Ui.iconButton("fth-zoom-out", "Zoom out (−)", () -> stage.zoomCentered(1 / 1.25)),
                Ui.iconButton("fth-zoom-in", "Zoom in (+)", () -> stage.zoomCentered(1.25)),
                Ui.iconButton("fth-maximize", "Fit (0)", stage::fitToWindow),
                Ui.button("1:1", null, stage::actualSize, "flat"),
                Ui.iconButton("fth-rotate-cw", "Rotate (R)", this::rotate),
                Ui.button("Convert", "fth-repeat", () -> ConvertDialog.open(app, List.of(file())), "flat"),
                Ui.button("Edit", "fth-edit-2", this::edit, "flat"));
        // SVG ist Text: Wer es aendern will, braucht den Editor
        editAsText = Ui.button("Edit as text", "fth-code", this::editAsText, "flat");
        bar.getChildren().add(editAsText);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("viewer-bar");
        below.getChildren().add(bar);
        root.setBottom(below);

        stage.enablePanning();
        stage.setOnLayout(this::showInfo);
        stage.setOnKeyPressed(this::onKey);
        load(file());
    }

    private void onKey(KeyEvent e) {
        switch (e.getCode()) {
            case LEFT -> step(-1);
            case RIGHT -> step(1);
            case PLUS, ADD -> stage.zoomCentered(1.25);
            case MINUS, SUBTRACT -> stage.zoomCentered(1 / 1.25);
            case DIGIT0, NUMPAD0 -> stage.fitToWindow();
            case R -> rotate();
            case T -> toggleStrip();
            default -> {
                return;
            }
        }
        e.consume();
    }

    private record Loaded(Image image, FileStamp stamp) {}

    private void toggleStrip() {
        stripWanted = !stripWanted;
        if (stripWanted) strip.show(file());
        else strip.setVisible(false);
    }

    private void choose(Path image) {
        if (editing() || opening || image.equals(file())) return;
        load(image);
        stage.requestFocus();
    }

    private void load(Path f) {
        show(f);
        if (stripWanted) strip.show(f);
        stamp = null;
        boolean svg = "svg".equals(FileTypes.extension(f));
        editAsText.setVisible(svg);
        editAsText.setManaged(svg);
        Async.run(() -> new Loaded(Pictures.read(f), FileStamp.of(f)), loaded -> {
            if (!f.equals(file())) return;
            stamp = loaded.stamp();
            stage.show(loaded.image());
            Ui.reveal(stage.view(), 0, 0);
        }, t -> {
            if (!f.equals(file())) return; // ein spaeteres Bild ist schon unterwegs
            stage.replace(null);
            info.setText("Can't read image: " + f.getFileName() + (FileTypes.needsImageConversion(f) && !Ffmpeg.available() ? ". " + Ffmpeg.MISSING : ""));
        });
    }

    /** Hat sich das Bild draussen geaendert, neu laden; Zoom, Ausschnitt und Drehung bleiben. */
    @Override
    public void reloadIfChanged() {
        FileStamp known = stamp;
        if (known == null || checking || editing()) return;
        checking = true;
        Path f = file();
        Async.run(() -> {
            FileStamp now = FileStamp.changed(f, known);
            return now == null ? null : new Loaded(Pictures.read(f), now);
        }, loaded -> {
            checking = false;
            if (loaded == null || editing() || !f.equals(file()) || stamp != known) return;
            stamp = loaded.stamp();
            stage.replace(loaded.image());
            strip.forget(f);
            app.activity.note("Reloaded " + Texts.name(f) + ", it changed on disk");
        }, t -> checking = false);
    }

    private void editAsText() {
        Path f = file();
        if (!"svg".equals(FileTypes.extension(f))) return;
        app.workspace().closeTab(this);
        app.workspace().openAsText(f);
    }

    private void showInfo() {
        Image i = stage.image();
        if (i != null) info.setText((int) i.getWidth() + " × " + (int) i.getHeight() + "   ·   " + Math.round(stage.zoomProperty().get() * 100) + " %");
    }

    private void rotate() {
        stage.setAngle((stage.angle() + 90) % 360);
    }

    // ---------------------------------------------------------------- Bearbeiten

    @Override
    public boolean editing() {
        return editor != null;
    }

    /** @param raw null = keine Rohdaten */
    private record Original(Image image, BufferedImage pixels, RawPhoto raw) {}

    @Override
    public void edit() {
        Path f = file();
        if (editing() || opening || stage.image() == null) return;
        opening = true;
        // Frisch von der Platte statt aus der Anzeige: Die kann aelter sein
        Async.run(() -> {
            if (RawPhoto.handles(f)) {
                RawPhoto raw = RawPhoto.open(f);
                BufferedImage pixels = ImageOps.argb(raw.develop(RawPhoto.Settings.NONE));
                return new Original(SwingFXUtils.toFXImage(pixels, null), pixels, raw);
            }
            Image image = Pictures.read(f);
            return new Original(image, ImageOps.argb(SwingFXUtils.fromFXImage(image, null)), null);
        }, original -> {
            opening = false;
            if (!f.equals(file())) return;
            editor = new ImageEditor(app, f, original.pixels(), original.image(), original.raw(), this::leaveEditor);
            modifiedProperty().bind(editor.modifiedProperty());
            root.setCenter(editor);
            root.setBottom(null);
            editor.focus();
        }, t -> {
            opening = false;
            app.workspace().toast("Can't read image: " + Texts.name(f), Tone.ERROR);
        });
    }

    private void leaveEditor() {
        modifiedProperty().unbind();
        modifiedProperty().set(false);
        editor = null;
        root.setCenter(stage);
        root.setBottom(below);
        strip.forget(file());
        load(file());
        stage.requestFocus();
    }

    @Override
    public void command(String command) {
        if (editing()) editor.command(command);
    }

    @Override
    public boolean confirmClose() {
        return !editing() || editor.confirmClose();
    }

    private void step(int by) {
        if (editing() || opening) return;
        Path current = file();
        Async.run(() -> {
            List<Path> images = Filmstrip.images(current.getParent());
            return images.isEmpty() ? current : images.get(Math.floorMod(images.indexOf(current) + by, images.size()));
        }, next -> {
            if (!next.equals(current)) load(next);
        });
    }

    @Override
    public Node content() { return root; }

    @Override
    public void onShown() {
        if (editing()) editor.focus();
        else stage.requestFocus();
    }
}
