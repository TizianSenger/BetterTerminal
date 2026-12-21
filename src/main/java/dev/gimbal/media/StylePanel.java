package dev.gimbal.media;

import dev.gimbal.core.Async;
import dev.gimbal.core.Texts;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.media.Grade.Group;
import dev.gimbal.media.Grade.Hue;
import dev.gimbal.media.Grade.Param;
import dev.gimbal.media.Style.Look;
import dev.gimbal.ui.Ui;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Slider;
import javafx.scene.effect.BlendMode;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleFunction;

/**
 * Looks und Regler fuer Licht, Farbe und Details, fuer Bilder und Videos dieselben. Das Feld haelt selbst keinen Stand:
 * Es zeigt den des Bildes und meldet, was der Nutzer aendern will.
 */
final class StylePanel {
    /** Das Bild oder Video, um das es geht. */
    interface Subject {
        Style style();

        /** @param amend gehoert noch zur vorigen Aenderung: Einmal ziehen ist einmal rueckgaengig */
        void change(Style next, boolean amend);
    }

    private static final int THUMB = 72;
    private static final double HISTOGRAM_HEIGHT = 60;
    /** So nah an der Mitte rastet ein Regler auf 0 ein. */
    private static final double SNAP = 0.02;

    private final AppContext app;
    private final Subject subject;
    private final Looks looks;
    private final Map<Param, Slider> sliders = new EnumMap<>(Param.class);
    private final Slider strength = new Slider(0, 1.5, 1);
    private final Node strengthRow = MediaUi.slider("Strength", strength, 1, v -> Math.round(v * 100) + " %");
    private final FlowPane cards = new FlowPane(4, 5);
    private final Map<Look, Button> cardOf = new LinkedHashMap<>();
    private final Canvas histogram = new Canvas(MediaUi.PANEL_WIDTH - 34, HISTOGRAM_HEIGHT);
    private final ComboBox<Hue> mixed = new ComboBox<>();
    private final Slider mixedHue = new Slider(-1, 1, 0);
    private final Slider mixedSaturation = new Slider(-1, 1, 0);
    private final Slider mixedLightness = new Slider(-1, 1, 0);
    /** Verkleinert und unbearbeitet; Grundlage der kleinen Vorschauen und von "Auto". */
    private BufferedImage picture;
    /** Die Regler werden nachgezogen, nicht vom Nutzer bewegt. */
    private boolean showing;
    /** Der Regler, an dem gerade gezogen wird und der schon etwas geaendert hat. */
    private Slider dragging;
    private long asked;

    StylePanel(AppContext app, Subject subject) {
        this.app = app;
        this.subject = subject;
        looks = new Looks(app.dirs.root().resolve("looks.json"));
        for (Param p : Param.values()) {
            if (p.group == Group.MIXER) continue;
            Slider s = new Slider(p.min, 1, 0);
            if (p.isHue()) s.getStyleClass().add("hue-slider");
            sliders.put(p, s);
            listen(s, v -> subject.style().with(p, v));
        }
        listen(strength, v -> subject.style().strong(v));
        mixed.getItems().setAll(Hue.values());
        mixed.setValue(Hue.RED);
        mixed.setMaxWidth(Double.MAX_VALUE);
        mixed.setAccessibleText("Color to change");
        mixed.setOnAction(e -> follow());
        listen(mixedHue, v -> subject.style().with(mixed.getValue().shift(), v));
        listen(mixedSaturation, v -> subject.style().with(mixed.getValue().saturation(), v));
        listen(mixedLightness, v -> subject.style().with(mixed.getValue().lightness(), v));
    }

    private void listen(Slider s, DoubleFunction<Style> next) {
        s.valueProperty().addListener((o, a, value) -> {
            if (showing) return;
            double v = Math.abs(value.doubleValue()) < SNAP ? 0 : value.doubleValue();
            boolean amend = dragging == s;
            dragging = s.isValueChanging() ? s : null;
            subject.change(next.apply(v), amend);
        });
        s.valueChangingProperty().addListener((o, a, changing) -> {
            if (!changing) dragging = null;
        });
    }

    // ---------------------------------------------------------------- Aufbau

    /** @param more weitere Abschnitte darunter */
    Node node(Node... more) {
        FlowPane buttons = new FlowPane(6, 6,
                MediaUi.button("Auto", "fth-zap", "Improve light and colors automatically", this::auto),
                MediaUi.button("Reset", "fth-rotate-ccw", "Remove the look and set all sliders to 0", () -> subject.change(Style.NONE, false)),
                MediaUi.button("Save look …", "fth-plus", "Keep these settings as your own look", this::saveLook));
        histogram.getStyleClass().add("histogram");
        loadLooks();
        List<Node> rows = new ArrayList<>(List.of(histogram, buttons,
                MediaUi.section("Looks", true, cards, strengthRow),
                section("Light", true, Group.LIGHT), section("Color", true, Group.COLOR),
                MediaUi.section("Color mixer", false, mixed, percent("Hue", mixedHue), percent("Saturation", mixedSaturation), percent("Lightness", mixedLightness)),
                section("Toning", false, Group.TONING), section("Effects", false, Group.EFFECTS), section("Detail", false, Group.DETAIL)));
        rows.addAll(List.of(more));
        return MediaUi.panel("Looks and colors", rows.toArray(Node[]::new));
    }

    private Node section(String title, boolean open, Group group) {
        List<Node> rows = new ArrayList<>();
        sliders.forEach((p, s) -> {
            if (p.group == group) rows.add(p == Param.EXPOSURE ? MediaUi.slider(p.title, s, 0, v -> String.format(Locale.ROOT, "%+.1f EV", v * 2))
                    : p.isHue() ? MediaUi.slider(p.title, s, 0, v -> Math.round(v * 360) + "°") : percent(p.title, s));
        });
        return MediaUi.section(title, open, rows.toArray(Node[]::new));
    }

    private static Node percent(String name, Slider slider) {
        return MediaUi.slider(name, slider, 0, v -> String.valueOf(Math.round(v * 100)));
    }

    // ---------------------------------------------------------------- Nachziehen

    /** Zeigt den jetzigen Stand, etwa nach Rueckgaengig. */
    void follow() {
        Style style = subject.style();
        showing = true;
        sliders.forEach((p, s) -> show(s, style.own().get(p)));
        show(strength, style.strength());
        Hue hue = mixed.getValue();
        show(mixedHue, style.own().get(hue.shift()));
        show(mixedSaturation, style.own().get(hue.saturation()));
        show(mixedLightness, style.own().get(hue.lightness()));
        showing = false;
        strengthRow.setDisable(style.look().equals(Look.ORIGINAL));
        markChosen();
    }

    /** Der Regler unter der Maus bleibt, wo er ist; sonst zuckte er beim Einrasten. */
    private void show(Slider s, double v) {
        if (dragging != s && !s.isValueChanging()) s.setValue(v);
    }

    private void markChosen() {
        Look chosen = subject.style().look();
        cardOf.forEach((look, card) -> {
            card.getStyleClass().remove("active");
            if (look.name().equals(chosen.name())) card.getStyleClass().add("active");
        });
    }

    /** Das unbearbeitete Bild fuer die kleinen Vorschauen. */
    void picture(BufferedImage image) {
        double factor = Math.min(1, 400.0 / Math.max(image.getWidth(), image.getHeight()));
        Async.run(() -> ImageOps.resize(image, (int) Math.round(image.getWidth() * factor), (int) Math.round(image.getHeight() * factor)), small -> {
            picture = small;
            drawCards();
        });
    }

    /** Zeichnet, wie sich Helligkeit und Farben im fertigen Bild verteilen. @param counts von {@link Develop#histogram} */
    void histogram(int[][] counts) {
        GraphicsContext g = histogram.getGraphicsContext2D();
        double w = histogram.getWidth();
        double h = histogram.getHeight();
        g.setGlobalBlendMode(BlendMode.SRC_OVER);
        g.clearRect(0, 0, w, h);
        double max = 1;
        // Ganz links und rechts stehen oft einzelne riesige Balken, sie wuerden den Rest platt druecken
        for (int c = 0; c < 3; c++) for (int i = 2; i < 254; i++) max = Math.max(max, counts[c][i]);
        Color[] colors = {Color.web("#e5484d"), Color.web("#30a46c"), Color.web("#3e8bff")};
        g.setGlobalBlendMode(BlendMode.SCREEN);
        for (int c = 0; c < 3; c++) {
            g.setFill(colors[c].deriveColor(0, 1, 1, 0.8));
            double bar = w / 256;
            for (int i = 0; i < 256; i++) {
                double height = Math.min(1, counts[c][i] / max) * h;
                g.fillRect(i * bar, h - height, bar + 0.5, height);
            }
        }
    }

    // ---------------------------------------------------------------- Looks

    private void loadLooks() {
        Async.run(looks::all, all -> {
            cardOf.clear();
            cards.getChildren().clear();
            for (Look look : all) {
                Button card = card(look);
                cardOf.put(look, card);
                cards.getChildren().add(card);
            }
            markChosen();
            drawCards();
        }, t -> app.workspace().toast("Couldn't read your looks: " + Texts.message(t), Tone.WARNING));
    }

    private Button card(Look look) {
        Button card = new Button(look.name());
        card.setMnemonicParsing(false);
        card.setContentDisplay(ContentDisplay.TOP);
        card.getStyleClass().add("look-card");
        card.setFocusTraversable(false);
        card.setTooltip(Ui.tooltip(look.name()));
        card.setOnAction(e -> subject.change(subject.style().with(look), false));
        if (look.custom()) {
            card.setContextMenu(new ContextMenu(Ui.menuItem("Delete this look", "fth-trash-2", () -> Async.run(() -> {
                looks.delete(look.name());
                return null;
            }, x -> loadLooks(), t -> app.workspace().toast("Couldn't delete the look: " + Texts.message(t), Tone.ERROR)))));
        }
        return card;
    }

    /** Jede Karte zeigt das eigene Bild in ihrem Look. */
    private void drawCards() {
        if (picture == null || cardOf.isEmpty()) return;
        long run = ++asked;
        double factor = Math.min(1, (double) THUMB / picture.getWidth());
        BufferedImage small = ImageOps.resize(picture, Math.max(1, (int) Math.round(picture.getWidth() * factor)), Math.max(1, (int) Math.round(picture.getHeight() * factor)));
        for (Map.Entry<Look, Button> e : cardOf.entrySet()) {
            Async.run(() -> (Image) SwingFXUtils.toFXImage(Develop.apply(small, e.getKey().grade()), null), image -> {
                if (run != asked) return;
                ImageView view = new ImageView(image);
                view.setFitWidth(THUMB);
                view.setFitHeight(THUMB * 0.7);
                view.setPreserveRatio(true);
                e.getValue().setGraphic(view);
            });
        }
    }

    private void saveLook() {
        Grade grade = subject.style().grade();
        if (grade.none()) {
            app.workspace().toast("Change something first, then save it as a look.", Tone.INFO);
            return;
        }
        app.workspace().prompt("Save look", "Name", "").ifPresent(name -> saveLook(name, grade));
    }

    void saveLook(String name, Grade grade) {
        if (Looks.taken(name)) {
            app.workspace().toast("“" + name + "” comes with Gimbal, please choose another name.", Tone.WARNING);
            return;
        }
        Async.run(() -> looks.save(name, grade), look -> {
            app.workspace().toast("Saved the look “" + name + "”", Tone.SUCCESS);
            loadLooks();
        }, t -> app.workspace().toast("Couldn't save the look: " + Texts.message(t), Tone.ERROR));
    }

    private void auto() {
        if (picture == null) return;
        BufferedImage now = picture;
        Async.run(() -> Develop.auto(now), grade -> {
            if (grade.none()) app.workspace().toast("There is nothing to improve here.", Tone.INFO);
            else subject.change(subject.style().with(grade), false);
        });
    }
}
