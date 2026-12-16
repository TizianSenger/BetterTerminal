package dev.nox.settings;

import dev.nox.ext.AppContext;
import dev.nox.ext.SettingsPage;
import dev.nox.ui.NoxTab;
import dev.nox.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Einstellungen: links die Seiten, rechts ihr Inhalt. */
public final class SettingsTab extends NoxTab {
    private final BorderPane root = new BorderPane();

    public SettingsTab(AppContext app) {
        super("Einstellungen", "fth-settings");
        VBox nav = new VBox(4);
        nav.getStyleClass().add("settings-nav");
        ToggleGroup group = new ToggleGroup();
        ScrollPane scroll = new ScrollPane();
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
                Node content = page.create().apply(app);
                StackPane center = new StackPane(content);
                center.setAlignment(Pos.TOP_CENTER);
                scroll.setContent(center);
                scroll.setVvalue(0);
                Ui.reveal(content, 12, 0);
            });
            nav.getChildren().add(b);
        }
        // Ein Klick auf die aktive Seite soll sie nicht abwaehlen.
        group.selectedToggleProperty().addListener((o, a, b) -> {
            if (b == null && a != null) a.setSelected(true);
        });
        // Schmales Fenster: nur noch Symbole
        root.widthProperty().addListener((o, a, w) -> {
            boolean narrow = w.doubleValue() < 620;
            nav.setPrefWidth(narrow ? 66 : 210);
            nav.getChildren().forEach(n -> ((ToggleButton) n).setContentDisplay(narrow ? ContentDisplay.GRAPHIC_ONLY : ContentDisplay.LEFT));
        });
        root.setLeft(nav);
        root.setCenter(scroll);
        if (!nav.getChildren().isEmpty()) ((ToggleButton) nav.getChildren().get(0)).setSelected(true);
    }

    public void select(String title) {
        for (Node n : ((VBox) root.getLeft()).getChildren()) {
            if (n instanceof ToggleButton b && b.getText().equals(title)) b.setSelected(true);
        }
    }

    @Override
    public Node content() { return root; }

    @Override
    public String key() { return "settings"; }
}
