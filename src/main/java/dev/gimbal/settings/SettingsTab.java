package dev.gimbal.settings;

import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.SettingsPage;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.ui.GimbalTab;
import dev.gimbal.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Einstellungen: links die Seiten, rechts ihr Inhalt. */
public final class SettingsTab extends GimbalTab {
    private final BorderPane root = new BorderPane();
    private final VBox nav = new VBox(1);
    private final ScrollPane scroll = new ScrollPane();
    private final AppContext app;
    private SettingsPage shown;

    public SettingsTab(AppContext app) {
        super("Settings", "fth-settings");
        this.app = app;
        ToggleGroup group = new ToggleGroup();
        scroll.setFitToWidth(true);
        for (SettingsPage page : app.settingsPages) {
            ToggleButton b = new ToggleButton(page.title(), Ui.icon(page.icon()));
            b.getStyleClass().add("nav-button");
            b.setGraphicTextGap(12);
            b.setTooltip(Ui.tooltip(page.title()));
            b.setMaxWidth(Double.MAX_VALUE);
            b.setToggleGroup(group);
            b.selectedProperty().addListener((o, a, on) -> {
                if (!on) return;
                shown = page;
                render();
            });
            nav.getChildren().add(b);
        }
        Ui.keepOneSelected(group);
        Button reset = new Button("Reset to defaults …", Ui.icon("fth-rotate-ccw"));
        reset.getStyleClass().add("nav-button");
        reset.setGraphicTextGap(12);
        reset.setTooltip(Ui.tooltip("Reset all settings to their defaults"));
        reset.setMaxWidth(Double.MAX_VALUE);
        reset.setOnAction(e -> reset());
        VBox.setVgrow(nav, Priority.ALWAYS);
        VBox side = new VBox(nav, reset);
        side.getStyleClass().add("settings-nav");
        // Schmales Fenster: nur noch Symbole
        root.widthProperty().addListener((o, a, w) -> {
            boolean narrow = w.doubleValue() < 620;
            side.setPrefWidth(narrow ? 66 : 210);
            ContentDisplay display = narrow ? ContentDisplay.GRAPHIC_ONLY : ContentDisplay.LEFT;
            nav.getChildren().stream().filter(ToggleButton.class::isInstance).forEach(n -> ((ToggleButton) n).setContentDisplay(display));
            reset.setContentDisplay(display);
        });
        root.setLeft(side);
        root.setCenter(scroll);
        nav.getChildren().stream().filter(ToggleButton.class::isInstance).findFirst().ifPresent(n -> ((ToggleButton) n).setSelected(true));
        dev.gimbal.ui.Motion.glide(nav);
    }

    private void render() {
        Node content = shown.create().apply(app);
        StackPane center = new StackPane(content);
        center.setAlignment(Pos.TOP_CENTER);
        scroll.setContent(center);
        scroll.setVvalue(0);
        Ui.reveal(content, 12, 0);
    }

    private void reset() {
        if (!app.workspace().confirm("Reset to defaults",
                "Reset all settings to their defaults? This includes theme, fonts and custom shortcuts, and it turns the companion off.\n\n"
                        + "Your to-dos, home page layout, trusted projects and weather location stay.", "Reset")) return;
        String jdk = app.prefs().lsp.javaHome;
        app.settings.reset();
        if (!jdk.equals(app.prefs().lsp.javaHome)) app.lsp.restart();
        render(); // die Seite zeigt sonst noch die alten Werte
        app.workspace().toast("All settings are back to their defaults.", Tone.SUCCESS);
    }

    public void select(String title) {
        for (Node n : nav.getChildren()) {
            if (n instanceof ToggleButton b && b.getText().equals(title)) b.setSelected(true);
        }
    }

    @Override
    public Node content() { return root; }

    @Override
    public String key() { return "settings"; }
}
