package dev.gimbal.media;

import dev.gimbal.core.Activity;
import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.core.Trash;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.media.ImageEdit.Step;
import dev.gimbal.media.ImageFiles.Format;
import dev.gimbal.media.ImageOps.Mark;
import dev.gimbal.media.ImageOps.Redaction;
import dev.gimbal.media.ImageOps.Shape;
import dev.gimbal.ui.Dialogs;
import dev.gimbal.ui.ImageStage;
import dev.gimbal.ui.Ui;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.Image;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Die Oberflaeche zum Bearbeiten eines Bildes: oben das Bild, unten die Werkzeuge. Was getan wird, merkt sich
 * {@link ImageEdit}; gerechnet wird im Hintergrund, das Fenster bleibt auch bei grossen Fotos bedienbar.
 */
public final class ImageEditor extends BorderPane implements MediaEditor {
    /** Ein Werkzeug fuer die Maus. Hoechstens eins von shape und redaction ist gesetzt. */
    enum Tool {
        MOVE("fth-mouse-pointer", "Select and move marks, drag the image", null, null),
        CROP("fth-crop", "Crop: drag a frame, Enter applies it", null, null),
        ARROW("fth-arrow-up-right", "Arrow", Shape.ARROW, null),
        LINE("fth-minus", "Line", Shape.LINE, null),
        RECT("fth-square", "Frame", Shape.RECT, null),
        ELLIPSE("fth-circle", "Ellipse", Shape.ELLIPSE, null),
        HIGHLIGHT("fth-edit-3", "Highlighter", Shape.HIGHLIGHT, null),
        PEN("fth-edit-2", "Pen", Shape.PEN, null),
        TEXT("fth-type", "Text: click where it goes", Shape.TEXT, null),
        STEP("fth-hash", "Numbered steps: 1, 2, 3 …", Shape.STEP, null),
        BLACK("fth-eye-off", "Black out, e.g. a password", null, Redaction.BLACK),
        PIXELATE("fth-grid", "Pixelate", null, Redaction.PIXELATE),
        BLUR("fth-droplet", "Blur", null, Redaction.BLUR),
        PICK("fth-target", "Pick a color: a click copies it", null, null);

        final String icon;
        final String tooltip;
        final Shape shape;
        final Redaction redaction;

        Tool(String icon, String tooltip, Shape shape, Redaction redaction) {
            this.icon = icon;
            this.tooltip = tooltip;
            this.shape = shape;
            this.redaction = redaction;
        }
    }

    /** Schrift und Nummern sind so viel groesser als der Strich. */
    private static final double TEXT_SCALE = 6;
    /** So nah muss die Maus an etwas sein, in Punkten auf dem Schirm. */
    private static final double REACH = 8;

    private final AppContext app;
    private final Path file;
    private final Runnable leave;
    private final ImageEdit edit;
    private final ImageStage stage = new ImageStage();
    private final ImageOverlay overlay = new ImageOverlay(stage);
    private final ReadOnlyBooleanWrapper modified = new ReadOnlyBooleanWrapper();

    private final Map<Tool, ToggleButton> tools = new EnumMap<>(Tool.class);
    private final ComboBox<Ratio> ratio = Ratio.chooser();
    private final Slider straighten = new Slider(-15, 15, 0);
    private final Label degrees = Ui.label("0°", "muted");
    private final HBox cropOptions = new HBox(4, ratio, Ui.button("Crop", "fth-check", () -> command("apply")), Ui.label("Straighten", "muted"), straighten, degrees);
    private final ColorPicker color = new ColorPicker(Color.web("#e5484d"));
    private final Slider thickness = new Slider(1, 40, 4);
    private final Label info = Ui.label("", "muted");
    private final Button undo = Ui.iconButton("fth-corner-up-left", "Undo (Ctrl+Z)", () -> command("undo"));
    private final Button redo = Ui.iconButton("fth-corner-up-right", "Redo (Ctrl+Y)", () -> command("redo"));
    private final Button save = Ui.button("Save", "fth-save", this::save, "primary");

    private final StylePanel style;
    private final ResizePanel resize;
    private final SavePanel saveAs;
    private final Node styleNode;
    private final Node resizeNode;
    private final Node saveNode;

    private Tool tool = Tool.MOVE;
    /** Der Schritt, den der Regler "Straighten" gerade aendert; null = beim naechsten Ziehen entsteht einer. */
    private Step straightened;
    private final Image originalImage;
    private BufferedImage shown;
    private boolean rendering;
    private boolean outdated;
    private boolean comparing;

    private CropBox crop;
    private CropBox.Grip grip;
    /** Wo die Maus gedrueckt wurde, in Bildpunkten; null = nicht gedrueckt. */
    private Point2D from;
    private final List<double[]> path = new ArrayList<>();
    private Step selected;
    private TextField typing;

    /**
     * @param original die Bildpunkte, image dasselbe zum Anzeigen; beides rechnet der Aufrufer im Hintergrund aus
     * @param leave    beendet die Bearbeitung; der Betrachter zeigt dann wieder die Datei
     */
    public ImageEditor(AppContext app, Path file, BufferedImage original, Image image, Runnable leave) {
        this.app = app;
        this.file = file;
        this.leave = leave;
        edit = new ImageEdit(original);
        shown = edit.original();
        originalImage = image;
        getStyleClass().addAll("viewer", "image-editor");

        style = new StylePanel(app, new StylePanel.Subject() {
            @Override
            public Style style() {
                return edit.style();
            }

            @Override
            public void change(Style next, boolean amend) {
                edit.style(next, amend);
                changed();
            }
        });
        resize = new ResizePanel(this::add);
        Format format = ImageFiles.writable(file);
        saveAs = new SavePanel(edit, format == null ? Format.PNG : format);
        styleNode = style.node();
        style.picture(edit.original());
        resizeNode = resize.node();
        saveNode = saveAs.node(this::chooseName);
        if (format == null) save.setTooltip(Ui.tooltip("This format can only be read, Gimbal saves a copy"));

        ratio.setOnAction(e -> {
            if (ratio.getValue().value() > 0) crop = centered();
            draw();
        });
        cropOptions.setAlignment(Pos.CENTER_LEFT);
        cropOptions.managedProperty().bind(cropOptions.visibleProperty());
        straighten.setPrefWidth(110);
        straighten.setFocusTraversable(false);
        straighten.setAccessibleText("Straighten");
        straighten.setTooltip(Ui.tooltip("Turn a crooked picture by a few degrees"));
        straighten.valueProperty().addListener((o, a, v) -> straighten(Math.round(v.doubleValue() * 10) / 10.0));
        color.getStyleClass().add("media-color");
        color.setTooltip(Ui.tooltip("Color of marks and borders"));
        color.setFocusTraversable(false);
        // Auf einem 4K-Screenshot waeren vier Punkte kaum zu sehen
        thickness.setValue(Math.max(3, Math.min(20, Math.max(shown.getWidth(), shown.getHeight()) / 300.0)));
        thickness.setPrefWidth(80);
        thickness.setTooltip(Ui.tooltip("Thickness and text size"));
        thickness.setFocusTraversable(false);

        setCenter(stage);
        setBottom(bar());
        stage.show(originalImage);
        stage.setOnLayout(this::draw);
        stage.setOnMousePressed(this::pressed);
        stage.setOnMouseDragged(this::dragged);
        stage.setOnMouseReleased(this::released);
        stage.setOnMouseMoved(e -> hover(e.getX(), e.getY()));
        select(Tool.MOVE);
        changed();
    }

    private Node bar() {
        ToggleGroup group = new ToggleGroup();
        for (Tool t : Tool.values()) tools.put(t, MediaUi.tool(group, t.icon, t.tooltip, () -> select(t)));
        Button compare = MediaUi.compare(this::compare);
        Button cancel = Ui.button("Cancel", null, this::cancel, "flat");
        Button copy = Ui.button("Save as …", null, () -> command("saveAs"));
        Button adjustButton = MediaUi.button("Adjust", "fth-sliders", "Looks, light and colors (C)", () -> command("adjust"));
        for (Button b : new Button[]{cancel, save, copy}) b.setFocusTraversable(false);

        FlowPane bar = new FlowPane(4, 4);
        bar.getStyleClass().addAll("viewer-bar", "media-bar");
        for (Tool t : Tool.values()) {
            if (t == Tool.ARROW || t == Tool.BLACK) bar.getChildren().add(MediaUi.separator());
            bar.getChildren().add(tools.get(t));
            if (t == Tool.CROP) bar.getChildren().addAll(cropOptions, shapeMenu());
        }
        bar.getChildren().addAll(MediaUi.separator(), color, thickness, adjustButton,
                MediaUi.separator(), undo, redo, compare, info, MediaUi.separator(), cancel, save, copy);
        return bar;
    }

    private Node shapeMenu() {
        MenuButton menu = new MenuButton("Shape", Ui.icon("fth-refresh-cw"));
        menu.setFocusTraversable(false);
        menu.getItems().addAll(
                Ui.menuItem("Rotate right", "fth-rotate-cw", () -> add(Step.reshape(img -> ImageOps.rotate(img, 1)))),
                Ui.menuItem("Rotate left", "fth-rotate-ccw", () -> add(Step.reshape(img -> ImageOps.rotate(img, -1)))),
                Ui.menuItem("Flip horizontally", "fth-code", () -> add(Step.reshape(img -> ImageOps.flip(img, true)))),
                Ui.menuItem("Flip vertically", "fth-chevrons-down", () -> add(Step.reshape(img -> ImageOps.flip(img, false)))),
                Ui.menuItem("Invert the colors", "fth-refresh-ccw", () -> add(Step.paint(ImageOps::invert))),
                Ui.menuItem("Resize …", "fth-minimize-2", () -> panel(resizeNode)),
                Ui.menuItem("Add a border in the chosen color", "fth-layout", this::addBorder));
        return menu;
    }

    // ---------------------------------------------------------------- Zustand

    @Override
    public ReadOnlyBooleanProperty modifiedProperty() {
        return modified.getReadOnlyProperty();
    }

    @Override
    public void focus() {
        stage.requestFocus();
    }

    /** True, solange das gezeigte Bild noch nicht zum letzten Schritt passt. */
    public boolean rendering() {
        return rendering;
    }

    /** Oeffnet ein Feld rechts, ein zweiter Klick schliesst es wieder. */
    private void panel(Node node) {
        setRight(getRight() == node ? null : node);
        if (getRight() == saveNode) saveAs.measure();
        focus();
    }

    /** Zum Speichern fehlt noch die Angabe, als was. */
    private void askFormat() {
        setRight(null);
        panel(saveNode);
    }

    private CropBox centered() {
        return CropBox.centered(shown.getWidth(), shown.getHeight(), ratio.getValue().value());
    }

    private void select(Tool t) {
        commitText();
        tool = t;
        tools.get(t).setSelected(true);
        cropOptions.setVisible(t == Tool.CROP);
        crop = t == Tool.CROP && ratio.getValue().value() > 0 ? centered() : null;
        selected = null;
        stage.setCursor(t == Tool.MOVE ? Cursor.DEFAULT : Cursor.CROSSHAIR);
        focus();
        draw();
    }

    private void add(Step step) {
        edit.add(step);
        crop = null;
        changed();
    }

    private void straighten(double angle) {
        degrees.setText(String.format(java.util.Locale.ROOT, "%.1f°", angle));
        if (straightened == null && angle == 0) return;
        Step before = straightened;
        Step now = Step.reshape(img -> ImageOps.straighten(img, angle));
        straightened = now;
        if (before == null) {
            add(now);
        } else {
            edit.amend(before, now);
            crop = null;
            changed();
        }
    }

    /** Kam etwas anderes dazu oder ging es zurueck, faengt der Regler wieder bei 0 an. */
    private void followStraighten() {
        if (straightened == null || edit.isLatest(straightened)) return;
        straightened = null;
        straighten.setValue(0);
    }

    /** Die Schritte sind anders: Knoepfe nachziehen und das Bild neu berechnen. */
    private void changed() {
        modified.set(edit.modified());
        undo.setDisable(!edit.canUndo());
        redo.setDisable(!edit.canRedo());
        save.setDisable(!modified.get());
        if (selected != null && !edit.steps().contains(selected)) selected = null;
        style.follow();
        followStraighten();
        render();
    }

    private record Picture(BufferedImage pixels, Image image, int[][] histogram) {}

    /** Hoechstens eine Berechnung gleichzeitig; kommt waehrenddessen etwas dazu, folgt danach genau eine mit dem neuesten Stand. */
    private void render() {
        if (rendering) {
            outdated = true;
            return;
        }
        rendering = true;
        Async.run(() -> {
            BufferedImage pixels = edit.render();
            return new Picture(pixels, SwingFXUtils.toFXImage(pixels, null), Develop.histogram(pixels));
        }, p -> {
            rendering = false;
            shown = p.pixels();
            style.histogram(p.histogram());
            resize.follow(shown.getWidth(), shown.getHeight());
            if (!comparing) stage.replace(p.image());
            if (getRight() == saveNode) saveAs.measure();
            draw();
            if (outdated) {
                outdated = false;
                render();
            }
        }, t -> {
            rendering = false;
            outdated = false;
            app.workspace().toast("That didn't work: " + Texts.message(t), Tone.ERROR);
            if (!edit.canUndo()) return;
            edit.undo(); // etwa zu wenig Speicher fuer die neue Groesse
            changed();
        });
    }

    private void compare(boolean on) {
        comparing = on;
        if (on) stage.replace(originalImage);
        else render();
    }

    private void draw() {
        String size = shown.getWidth() + " × " + shown.getHeight() + "   ·   " + Math.round(stage.zoomProperty().get() * 100) + " %";
        info.setText(crop == null ? size : size + "   ·   crop " + crop.toBox().width() + " × " + crop.toBox().height());
        overlay.clear();
        if (comparing) return;
        if (crop != null) overlay.crop(crop, shown.getWidth(), shown.getHeight());
        if (selected != null) overlay.selection(ImageOps.bounds(selected.mark()));
        if (!path.isEmpty()) {
            if (tool.redaction != null) overlay.selection(corners());
            else overlay.mark(mark(path, null));
        }
        if (typing != null) placeText();
    }

    // ---------------------------------------------------------------- Maus

    private double reach() {
        return REACH / stage.zoomProperty().get();
    }

    private void hover(double x, double y) {
        if (tool != Tool.CROP) return;
        Point2D p = stage.toImage(x, y);
        CropBox.Grip g = crop == null ? null : crop.gripAt(p.getX(), p.getY(), reach());
        stage.setCursor(g == null ? Cursor.CROSSHAIR : ImageOverlay.cursor(g));
    }

    private void pressed(MouseEvent e) {
        boolean wrote = typing != null;
        commitText();
        focus();
        from = null;
        if (comparing) return;
        if (e.getButton() != MouseButton.PRIMARY) {
            stage.startPan(e);
            return;
        }
        from = stage.toImage(e.getX(), e.getY());
        path.clear();
        switch (tool) {
            case MOVE -> {
                selected = edit.markAt(from.getX(), from.getY(), reach());
                if (selected == null) stage.startPan(e);
                if (selected == null && e.getClickCount() == 2) stage.fitToWindow();
            }
            case CROP -> {
                grip = crop == null ? null : crop.gripAt(from.getX(), from.getY(), reach());
                if (grip == null) crop = null;
            }
            case PICK -> pick(from);
            case TEXT -> {
                if (!wrote) startText(from); // der erste Klick daneben schliesst nur das vorige Feld
            }
            case STEP -> add(Step.mark(mark(List.of(point(from)), String.valueOf(edit.nextNumber()))));
            default -> path.add(point(from));
        }
        draw();
    }

    private static double[] point(Point2D p) {
        return new double[]{p.getX(), p.getY()};
    }

    private void dragged(MouseEvent e) {
        if (comparing) return;
        if (from == null || tool == Tool.MOVE && selected == null) {
            stage.pan(e);
            return;
        }
        Point2D p = stage.toImage(e.getX(), e.getY());
        if (tool == Tool.MOVE) {
            overlay.clear();
            overlay.selection(ImageOps.bounds(moved(p)));
            return;
        }
        if (tool == Tool.CROP) dragCrop(p);
        else if (!path.isEmpty()) path.add(point(p));
        draw();
    }

    /** Die ausgewaehlte Markierung, von der gedrueckten Stelle nach p geschoben. */
    private Mark moved(Point2D p) {
        return ImageEdit.moved(selected.mark(), p.getX() - from.getX(), p.getY() - from.getY());
    }

    private void dragCrop(Point2D p) {
        double r = ratio.getValue().value();
        if (grip == null) {
            crop = CropBox.between(from.getX(), from.getY(), p.getX(), p.getY(), r, shown.getWidth(), shown.getHeight());
        } else {
            crop = crop.drag(grip, p.getX() - from.getX(), p.getY() - from.getY(), r, shown.getWidth(), shown.getHeight());
            from = p;
        }
    }

    private void released(MouseEvent e) {
        if (from == null) return;
        Point2D p = stage.toImage(e.getX(), e.getY());
        if (tool == Tool.MOVE && selected != null && from.distance(p) > 1 / stage.zoomProperty().get()) {
            Step moved = Step.mark(moved(p));
            edit.replace(selected, moved);
            selected = moved;
            changed();
        } else if (path.size() > 1) {
            finishShape();
        }
        from = null;
        path.clear();
        draw();
    }

    /** Links, oben, rechts, unten des gezogenen Bereichs. */
    private double[] corners() {
        double[] a = path.get(0);
        double[] b = path.get(path.size() - 1);
        return new double[]{Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.max(a[0], b[0]), Math.max(a[1], b[1])};
    }

    private void finishShape() {
        double[] c = corners();
        if (tool.redaction != null) {
            ImageOps.Box box = ImageOps.Box.of(c[0], c[1], c[2], c[3]);
            Redaction how = tool.redaction;
            add(Step.paint(img -> ImageOps.redact(img, box, how)));
        } else if (tool == Tool.PEN || Math.max(c[2] - c[0], c[3] - c[1]) >= 2) {
            add(Step.mark(mark(path, null)));
        }
    }

    private Mark mark(List<double[]> points, String text) {
        boolean letters = tool.shape == Shape.TEXT || tool.shape == Shape.STEP;
        List<double[]> used = tool.shape == Shape.PEN || points.size() < 2 ? points : List.of(points.get(0), points.get(points.size() - 1));
        return new Mark(tool.shape, used, awtColor().getRGB(), thickness.getValue() * (letters ? TEXT_SCALE : 1), text);
    }

    private java.awt.Color awtColor() {
        Color c = color.getValue();
        return new java.awt.Color((float) c.getRed(), (float) c.getGreen(), (float) c.getBlue(), (float) c.getOpacity());
    }

    private void pick(Point2D p) {
        if (p.getX() < 0 || p.getY() < 0 || p.getX() >= shown.getWidth() || p.getY() >= shown.getHeight()) return;
        String hex = ImageOps.hex(shown, (int) p.getX(), (int) p.getY());
        Ui.copy(hex);
        color.setValue(Color.web(hex));
        java.awt.Color c = java.awt.Color.decode(hex);
        app.workspace().toast("Copied " + hex + "   rgb(" + c.getRed() + ", " + c.getGreen() + ", " + c.getBlue() + ")", Tone.SUCCESS);
    }

    private void addBorder() {
        java.awt.Color background = awtColor();
        int padding = Math.max(16, Math.max(shown.getWidth(), shown.getHeight()) / 25);
        add(Step.reshape(img -> ImageOps.frame(img, padding, background, padding / 4, true)));
    }

    // ---------------------------------------------------------------- Text

    private void startText(Point2D at) {
        typing = new TextField();
        typing.setPromptText("Type, Enter to place");
        typing.getStyleClass().add("media-text");
        typing.setUserData(at);
        typing.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) commitText();
            else if (e.getCode() == KeyCode.ESCAPE) dropText();
            else return;
            focus();
            e.consume();
        });
        stage.overlay(typing);
        placeText();
        typing.requestFocus();
    }

    private void placeText() {
        Point2D at = (Point2D) typing.getUserData();
        Point2D p = stage.toStage(at.getX(), at.getY());
        typing.resizeRelocate(p.getX(), p.getY(), 220, 30);
    }

    private void dropText() {
        stage.getChildren().remove(typing);
        typing = null;
    }

    private void commitText() {
        if (typing == null) return;
        String text = typing.getText().strip();
        Point2D at = (Point2D) typing.getUserData();
        dropText();
        if (!text.isEmpty()) add(Step.mark(mark(List.of(point(at)), text)));
    }

    // ---------------------------------------------------------------- Befehle

    @Override
    public void command(String command) {
        switch (command) {
            case "undo", "redo" -> {
                commitText();
                if ("undo".equals(command)) edit.undo();
                else edit.redo();
                crop = null;
                changed();
            }
            case "apply" -> {
                if (crop == null) return;
                ImageOps.Box box = crop.toBox();
                add(Step.reshape(img -> ImageOps.crop(img, box)));
                select(Tool.MOVE);
            }
            case "cancel" -> {
                if (crop == null) select(Tool.MOVE);
                crop = null;
                draw();
            }
            case "delete" -> {
                if (selected == null) return;
                edit.remove(selected);
                changed();
            }
            case "save" -> save();
            case "saveAs" -> panel(saveNode);
            case "adjust" -> panel(styleNode);
            default -> { } // Befehle fuer Video und Audio
        }
    }

    private void cancel() {
        commitText();
        if (modified.get() && !app.workspace().confirm("Discard changes", "Discard your changes to " + Texts.name(file) + "?", "Discard")) return;
        leave.run();
    }

    // ---------------------------------------------------------------- Speichern

    private void save() {
        commitText();
        if (!modified.get()) return;
        Format format = ImageFiles.writable(file);
        if (format == null) {
            askFormat();
            return;
        }
        String kept = Trash.available() ? "The original goes to the recycle bin." : "There is no recycle bin here, the original will be gone.";
        if (app.workspace().confirm("Save image", "Overwrite " + Texts.name(file) + "? " + kept, "Overwrite")) write(file, format, ImageFiles.QUALITY);
    }

    private void chooseName(Format format, double quality) {
        commitText();
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save image as");
        chooser.setInitialDirectory(ImageFiles.folder(file).toFile());
        chooser.setInitialFileName(Texts.name(ImageFiles.copyName(file, format.extension())));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(format.toString(), "*." + format.extension()));
        File chosen = chooser.showSaveDialog(getScene().getWindow());
        if (chosen != null) saveAs(chosen.toPath(), format, quality);
    }

    /** Nach einer vorhandenen Datei hat das Auswahlfenster schon gefragt, nach den Dateien eines PNG-Satzes nicht. */
    public void saveAs(Path target, Format format, double quality) {
        List<Path> there = ImageFiles.existing(target, format);
        if (format == Format.PNG_SET && !there.isEmpty() && !app.workspace().confirm("Save image", "Overwrite "
                + Texts.count(there.size(), "existing file", "existing files") + ", such as " + Texts.name(there.get(0)) + "?", "Overwrite")) return;
        write(target, format, quality);
    }

    private void write(Path target, Format format, double quality) {
        List<Step> steps = edit.steps();
        Activity.Task task = app.activity.start("Saving " + Texts.name(target) + " …");
        Async.run(() -> {
            ImageFiles.write(edit.render(steps), target, format, quality);
            return null;
        }, x -> {
            task.done("Saved " + Texts.name(target));
            app.workspace().toast("Saved " + Texts.name(target), Tone.SUCCESS);
            // Symbole sind nur ein Abzug; das Bild selbst ist damit nicht gesichert
            if (format == Format.ICO || format == Format.PNG_SET) return;
            edit.saved(steps);
            modified.set(edit.modified());
            save.setDisable(!modified.get());
            if (modified.get()) return; // inzwischen weitergearbeitet
            leave.run();
            if (!target.toAbsolutePath().normalize().equals(file.toAbsolutePath().normalize())) app.workspace().openFile(target);
        }, t -> {
            task.failed("Couldn't save " + Texts.name(target));
            app.workspace().toast("Couldn't save " + Texts.name(target) + ": " + Texts.message(t), Tone.ERROR);
        });
    }

    @Override
    public boolean confirmClose() {
        commitText();
        if (!modified.get()) return true;
        return switch (Dialogs.askSave(app.workspace().scene(), Texts.name(file))) {
            case SAVE -> saveNow();
            case DISCARD -> true;
            case CANCEL -> false;
        };
    }

    /** Speichert sofort, das Fenster wartet so lange: Danach ist der Tab zu, vielleicht auch Gimbal. */
    public boolean saveNow() {
        Format format = ImageFiles.writable(file);
        if (format == null) {
            askFormat();
            return false;
        }
        try {
            ImageFiles.write(edit.render(), file, format, ImageFiles.QUALITY);
            edit.saved(edit.steps());
            return true;
        } catch (IOException | RuntimeException e) {
            app.workspace().toast("Couldn't save " + Texts.name(file) + ": " + Texts.message(e), Tone.ERROR);
            return false;
        }
    }
}
