package dev.gimbal.ui;

import dev.gimbal.theme.NativeWindow;
import dev.gimbal.theme.Theme;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.TextInputDialog;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;

import java.util.Optional;

/** Rueckfragen im Look der App. */
public final class Dialogs {
    public enum SaveChoice { SAVE, DISCARD, CANCEL }

    private Dialogs() {}

    private static void style(Dialog<?> dialog, Scene owner) {
        dialog.initOwner(owner.getWindow());
        dialog.setHeaderText(null);
        dialog.setGraphic(null);
        dialog.getDialogPane().getStylesheets().setAll(owner.getStylesheets());
        // Nicht dialog.setOnShown: Bei wartenden Dialogen kommt das, bevor es das Fenster gibt, und die Titelleiste bliebe weiss
        dialog.getDialogPane().getScene().getWindow().addEventHandler(WindowEvent.WINDOW_SHOWN, e -> {
            if (e.getSource() instanceof Stage stage && owner.getProperties().get(Theme.class) instanceof Theme theme) NativeWindow.applyTheme(stage, theme);
        });
    }

    private static Optional<ButtonType> ask(Scene owner, String title, String message, ButtonType... buttons) {
        Alert a = new Alert(Alert.AlertType.NONE, message, buttons);
        a.setTitle(title);
        style(a, owner);
        return a.showAndWait();
    }

    /** Ein Dialog mit eigenem Inhalt. @return true, wenn der Nutzer auf den Knopf ok gedrueckt hat */
    public static boolean show(Scene owner, String title, javafx.scene.Node content, String ok) {
        Dialog<ButtonType> d = new Dialog<>();
        d.setTitle(title);
        d.setResizable(true);
        d.getDialogPane().setContent(content);
        ButtonType yes = new ButtonType(ok, ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().addAll(yes, new ButtonType("Cancel", ButtonData.CANCEL_CLOSE));
        style(d, owner);
        // Klappt der Inhalt etwas auf, waechst das Fenster mit
        content.layoutBoundsProperty().addListener((o, a, b) -> javafx.application.Platform.runLater(() -> {
            if (d.isShowing()) d.getDialogPane().getScene().getWindow().sizeToScene();
        }));
        return d.showAndWait().filter(b -> b == yes).isPresent();
    }

    public static boolean confirm(Scene owner, String title, String message, String yes) {
        ButtonType ok = new ButtonType(yes, ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("Cancel", ButtonData.CANCEL_CLOSE);
        return ask(owner, title, message, ok, cancel).filter(b -> b == ok).isPresent();
    }

    public static SaveChoice askSave(Scene owner, String name) {
        ButtonType save = new ButtonType("Save", ButtonData.YES);
        ButtonType discard = new ButtonType("Discard", ButtonData.NO);
        ButtonType cancel = new ButtonType("Cancel", ButtonData.CANCEL_CLOSE);
        ButtonType choice = ask(owner, "Unsaved changes", "Save changes to " + name + "?",
                save, discard, cancel).orElse(cancel);
        return choice == save ? SaveChoice.SAVE : choice == discard ? SaveChoice.DISCARD : SaveChoice.CANCEL;
    }

    public static Optional<String> prompt(Scene owner, String title, String message, String initial) {
        TextInputDialog d = new TextInputDialog(initial);
        d.setTitle(title);
        style(d, owner);
        d.setContentText(message);
        return d.showAndWait().map(String::trim).filter(s -> !s.isEmpty());
    }

    /** Mehrere Eintraege ankreuzen, alle sind vorausgewaehlt. @return die Nummern der angekreuzten, leer bei Abbruch */
    public static Optional<java.util.List<Integer>> chooseMany(Scene owner, String title, String message, java.util.List<String> items) {
        javafx.scene.control.Dialog<java.util.List<Integer>> d = new javafx.scene.control.Dialog<>();
        d.setTitle(title);
        javafx.scene.layout.VBox box = new javafx.scene.layout.VBox(8);
        javafx.scene.control.Label text = new javafx.scene.control.Label(message);
        text.setWrapText(true);
        box.getChildren().add(text);
        java.util.List<javafx.scene.control.CheckBox> boxes = new java.util.ArrayList<>();
        for (String item : items) {
            javafx.scene.control.CheckBox c = new javafx.scene.control.CheckBox(item);
            c.setMnemonicParsing(false);
            c.setSelected(true);
            boxes.add(c);
        }
        box.getChildren().addAll(boxes);
        d.getDialogPane().setContent(box);
        ButtonType ok = new ButtonType("OK", ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().addAll(ok, ButtonType.CANCEL);
        d.setResultConverter(b -> {
            if (b != ok) return null;
            java.util.List<Integer> chosen = new java.util.ArrayList<>();
            for (int i = 0; i < boxes.size(); i++) if (boxes.get(i).isSelected()) chosen.add(i);
            return chosen;
        });
        style(d, owner);
        return d.showAndWait();
    }

    /** Wie {@link #prompt}, aber das Getippte bleibt verdeckt, etwa fuer ein Passwort. Leerzeichen zaehlen mit. */
    public static Optional<String> promptSecret(Scene owner, String title, String message) {
        javafx.scene.control.Dialog<String> d = new javafx.scene.control.Dialog<>();
        d.setTitle(title);
        javafx.scene.control.PasswordField field = new javafx.scene.control.PasswordField();
        field.setPromptText(title);
        javafx.scene.control.Label text = new javafx.scene.control.Label(message);
        text.setWrapText(true);
        javafx.scene.layout.VBox box = new javafx.scene.layout.VBox(8, text, field);
        d.getDialogPane().setContent(box);
        ButtonType ok = new ButtonType("OK", ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().addAll(ok, ButtonType.CANCEL);
        d.setResultConverter(b -> b == ok ? field.getText() : null);
        style(d, owner);
        javafx.application.Platform.runLater(field::requestFocus);
        return d.showAndWait().filter(s -> !s.isEmpty());
    }
}
