package dev.nox.home;

import dev.nox.core.Async;
import dev.nox.ext.AppContext;
import dev.nox.ext.HomeWidget;
import dev.nox.terminal.ShellProfile;
import dev.nox.ui.NoxTab;
import dev.nox.ui.Ui;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Startseite aus den registrierten {@link HomeWidget}s. */
public final class HomeTab extends NoxTab {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final ScrollPane scroll;

    public HomeTab(AppContext app) {
        super("Start", "fth-home");
        VBox column = new VBox(26);
        column.setMaxWidth(1080);
        column.getStyleClass().add("home");
        int i = 0;
        for (HomeWidget w : app.homeWidgets) {
            Node n = w.create().apply(app);
            column.getChildren().add(n);
            Ui.reveal(n, 16, 60 * i++);
        }
        StackPane center = new StackPane(column);
        center.setAlignment(Pos.TOP_CENTER);
        scroll = new ScrollPane(center);
        scroll.setFitToWidth(true);
    }

    @Override
    public Node content() { return scroll; }

    @Override
    public String key() { return "home"; }

    // ---------------------------------------------------------------- Eingebaute Widgets

    public static Node greeting(AppContext app) {
        Label hello = Ui.label("", "greeting");
        Label date = Ui.label("", "muted", "greeting-date");
        Label clock = Ui.label("", "clock");
        Runnable tick = () -> {
            LocalDateTime now = LocalDateTime.now();
            int h = now.getHour();
            hello.setText(h < 5 ? "Gute Nacht" : h < 11 ? "Guten Morgen" : h < 18 ? "Moin" : "Guten Abend");
            date.setText(DATE.format(now));
            clock.setText(TIME.format(now));
        };
        tick.run();
        Timeline timer = new Timeline(new KeyFrame(Duration.seconds(1), e -> tick.run()));
        timer.setCycleCount(Animation.INDEFINITE);
        HBox row = new HBox(new VBox(2, hello, date), Ui.spacer(), clock);
        row.setAlignment(Pos.BOTTOM_LEFT);
        row.sceneProperty().addListener((o, a, scene) -> {
            if (scene != null) {
                tick.run();
                timer.play();
            } else {
                timer.stop();
            }
        });
        return row;
    }

    public static Node quickStart(AppContext app) {
        FlowPane shells = new FlowPane(10, 10);
        for (ShellProfile p : app.shells.all()) {
            shells.getChildren().add(tile(p.name(), p.icon(), () -> app.workspace().openTerminal(p, null)));
        }
        VBox box = new VBox(12, Ui.label("Terminal öffnen", "section-title"), shells);

        FlowPane folders = new FlowPane(10, 10);
        VBox recent = new VBox(12, Ui.label("Zuletzt benutzte Ordner", "section-title"), folders);
        recent.setVisible(false);
        recent.setManaged(false);
        Async.run(() -> app.history.ranked(8), dirs -> {
            for (Path d : dirs) {
                String name = d.getFileName() == null ? d.toString() : d.getFileName().toString();
                Button b = tile(name, "fth-folder", () -> app.workspace().openTerminal(null, d));
                b.setTooltip(Ui.tooltip(d.toString()));
                folders.getChildren().add(b);
            }
            recent.setVisible(!dirs.isEmpty());
            recent.setManaged(!dirs.isEmpty());
        });
        return new VBox(24, box, recent);
    }

    private static Button tile(String text, String icon, Runnable action) {
        Button b = Ui.button(text, icon, action, "tile");
        b.setMnemonicParsing(false);
        b.setGraphicTextGap(10);
        b.setOnMouseEntered(e -> Ui.animate(b.translateYProperty(), -2, 150, null));
        b.setOnMouseExited(e -> Ui.animate(b.translateYProperty(), 0, 150, null));
        return b;
    }
}
