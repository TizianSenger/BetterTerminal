package dev.gimbal.weather;

import dev.gimbal.ext.AppContext;
import dev.gimbal.ui.Ui;
import javafx.animation.PauseTransition;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/** Ortssuche fuers Wetter. Speichert die Auswahl in den Einstellungen. */
public final class PlacePicker extends VBox {
    private final AppContext app;
    private final TextField field = new TextField();
    private final VBox results = new VBox(2);
    private final PauseTransition delay = new PauseTransition(Duration.millis(350));

    public PlacePicker(AppContext app) {
        super(6);
        this.app = app;
        field.setPromptText("Search a city, e.g. Hamburg");
        field.setMaxWidth(360);
        results.setMaxWidth(360);
        getChildren().addAll(field, results);
        field.textProperty().addListener((o, a, b) -> delay.playFromStart());
        field.setOnAction(e -> search());
        delay.setOnFinished(e -> search());
    }

    private void search() {
        delay.stop();
        String query = field.getText().trim();
        results.getChildren().clear();
        if (query.length() < 2) return;
        app.weather.search(query, places -> {
            if (!query.equals(field.getText().trim())) return;
            results.getChildren().clear();
            if (places.isEmpty()) results.getChildren().add(Ui.label("No place found.", "muted"));
            for (WeatherService.Place p : places) {
                Button b = Ui.button(p.display(), "fth-map-pin", () -> choose(p), "list-button");
                b.setMnemonicParsing(false);
                b.setMaxWidth(Double.MAX_VALUE);
                results.getChildren().add(b);
            }
        }, t -> results.getChildren().setAll(Ui.label("Place search not reachable.", "muted")));
    }

    private void choose(WeatherService.Place p) {
        field.clear();
        delay.stop();
        results.getChildren().clear();
        app.settings.update(s -> {
            s.weather.city = p.name();
            s.weather.latitude = p.latitude();
            s.weather.longitude = p.longitude();
        });
    }
}
