package dev.gimbal.companion;

import dev.gimbal.core.Async;
import dev.gimbal.core.Settings;
import dev.gimbal.ext.AppContext;
import dev.gimbal.settings.Form;
import dev.gimbal.ui.Ui;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ColorPicker;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Einstellungsseite des Companions mit lebender Vorschau. */
public final class CompanionPage {
    private CompanionPage() {}

    public static Node create(AppContext app) {
        Form f = new Form(app.settings, "Companion",
                "A small robot that lives on your desktop, always on top, and shows what your work is up to.");
        Node enabled = f.toggle("Show the companion", "Drag him around, throw him, click him. Right-click for more.",
                s -> s.companion.enabled, (s, v) -> s.companion.enabled = v);
        VBox colors = new VBox(10, swatches(app));
        Runnable refresh = () -> colors.getChildren().setAll(swatches(app));
        whileShown(colors, () -> app.settings.onChange(s -> refresh.run()));
        HBox top = new HBox(26, new Preview(app), new VBox(12, Ui.label("Color", "section-title"), colors));
        top.setAlignment(Pos.CENTER_LEFT);
        f.section("Desktop", enabled);
        f.add(top);
        f.section("Size", sizes(f));
        f.section("Behavior",
                f.toggle("Goes for a walk", "Now and then he rolls somewhere else, also to another monitor. Put him down above the taskbar and he stays there.",
                        s -> s.companion.strolls, (s, v) -> s.companion.strolls = v),
                f.toggle("Tells you when long commands finish", "Comes to your mouse pointer and waves if you are in another window. Click him to see the terminal.",
                        s -> s.companion.talks, (s, v) -> s.companion.talks = v),
                f.toggle("Headphones while music plays", "Reads only how loud the speakers are, never what is playing. Nothing is recorded.",
                        s -> s.companion.headphones, (s, v) -> s.companion.headphones = v),
                f.toggle("Hides during full-screen apps", "Games, videos and presentations (Windows)",
                        s -> s.companion.hideInFullScreen, (s, v) -> s.companion.hideInFullScreen = v));
        return f;
    }

    /** Ein Regler je Monitor: Was auf dem grossen passt, ist auf dem Laptop schnell zu viel. */
    private static Node[] sizes(Form f) {
        List<CompanionWindow.Monitor> monitors = CompanionWindow.monitors();
        List<Node> rows = new ArrayList<>();
        for (CompanionWindow.Monitor m : monitors) {
            String label = monitors.size() == 1 ? "Size" : "Monitor " + (rows.size() + 1) + " (" + m.name() + ")";
            rows.add(f.slider(label, rows.isEmpty() ? "Or turn the mouse wheel over him, it changes the monitor he is on." : "",
                    CompanionWindow.MIN_SIZE, CompanionWindow.MAX_SIZE, 10, v -> (int) v + " px",
                    s -> s.companion.sizes.getOrDefault(m.key(), s.companion.size),
                    (s, v) -> s.companion.sizes.put(m.key(), v.intValue())));
        }
        return rows.toArray(Node[]::new);
    }

    private static Node swatches(AppContext app) {
        Settings.Companion c = app.prefs().companion;
        FlowPane row = new FlowPane(6, 6);
        row.setPrefWrapLength(340);
        for (Map.Entry<String, String> p : CompanionColors.PRESETS.entrySet()) {
            row.getChildren().add(swatch(p.getKey(), Color.web(p.getValue()), p.getValue().equals(c.color), () -> choose(app, p.getValue())));
        }
        Button theme = swatch("Accent color of the theme", Color.web(app.themes.current().accent()), CompanionColors.THEME.equals(c.color),
                () -> choose(app, CompanionColors.THEME));
        theme.setText("Theme");
        theme.getStyleClass().add("wide");
        boolean own = !CompanionColors.THEME.equals(c.color) && !CompanionColors.PRESETS.containsValue(c.color);
        java.awt.Color now = CompanionColors.resolve(c.color, app.themes.current().accent());
        ColorPicker picker = new ColorPicker(Color.rgb(now.getRed(), now.getGreen(), now.getBlue()));
        picker.getStyleClass().addAll("button", "companion-picker");
        if (own) picker.getStyleClass().add("active");
        picker.setTooltip(Ui.tooltip("Your own color"));
        picker.setOnAction(e -> {
            Color v = picker.getValue();
            choose(app, String.format("#%02x%02x%02x", Math.round(v.getRed() * 255), Math.round(v.getGreen() * 255), Math.round(v.getBlue() * 255)));
        });
        HBox more = new HBox(6, theme, picker);
        more.setAlignment(Pos.CENTER_LEFT);
        return new VBox(8, row, more);
    }

    private static void choose(AppContext app, String color) {
        app.settings.update(s -> s.companion.color = color);
    }

    private static Button swatch(String name, Color color, boolean active, Runnable choose) {
        Button b = new Button();
        b.setGraphic(new Circle(10, color));
        b.setAccessibleText(name);
        b.setTooltip(Ui.tooltip(name));
        b.getStyleClass().addAll("flat", "companion-swatch");
        if (active) b.getStyleClass().add("active");
        b.setOnAction(e -> choose.run());
        return b;
    }

    /** Meldet etwas an, solange das Element zu sehen ist. */
    private static void whileShown(Node node, java.util.function.Supplier<Runnable> start) {
        Runnable[] stop = {null};
        node.sceneProperty().addListener((o, a, scene) -> {
            if (stop[0] != null) stop[0].run();
            stop[0] = scene == null ? null : start.get();
        });
    }

    /** Derselbe Renderer wie auf dem Desktop, hier in die Seite gezeichnet. */
    private static final class Preview extends StackPane {
        private static final int SIZE = 190;
        private static final int FRAME_MS = 60;

        private final AppContext app;
        private final ImageView view = new ImageView();
        private FigureRenderer renderer;
        private FigureRenderer.Frame frame;
        private double time;
        private boolean busy;

        Preview(AppContext app) {
            this.app = app;
            view.setFitWidth(SIZE);
            view.setFitHeight(SIZE);
            getChildren().add(view);
            setMinSize(SIZE, SIZE);
            setAccessibleText("Preview of the companion");
            Timeline clock = new Timeline(new KeyFrame(Duration.millis(FRAME_MS), e -> draw()));
            clock.setCycleCount(Animation.INDEFINITE);
            whileShown(this, () -> {
                clock.play();
                return clock::stop;
            });
        }

        private void draw() {
            time += FRAME_MS / 1000.0;
            if (busy) return;
            busy = true;
            double scale = getScene() == null || getScene().getWindow() == null ? 1 : getScene().getWindow().getOutputScaleX();
            int px = (int) Math.round(SIZE * Math.min(2, scale));
            FigurePose.Input in = new FigurePose.Input();
            in.state = time % 10 < 4 ? FigurePose.State.WAVE : FigurePose.State.IDLE;
            in.t = time;
            int rgb = CompanionColors.resolve(app.prefs().companion.color, app.themes.current().accent()).getRGB();
            FigureRenderer.Frame next = FigureRenderer.Frame.next(frame, FigurePose.of(in), FRAME_MS / 1000.0);
            frame = next;
            Async.run(() -> {
                if (renderer == null || renderer.size() != px) renderer = new FigureRenderer(px);
                renderer.setShell(rgb);
                return SwingFXUtils.toFXImage(renderer.render(next), null);
            }, (WritableImage image) -> {
                view.setImage(image);
                busy = false;
            });
        }
    }
}
