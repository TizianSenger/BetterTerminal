package dev.nox.ui;

import dev.nox.theme.NativeWindow;
import dev.nox.theme.Theme;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.TextInputDialog;
import javafx.stage.Stage;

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
        dialog.setOnShown(e -> {
            if (dialog.getDialogPane().getScene().getWindow() instanceof Stage stage
                    && owner.getProperties().get(Theme.class) instanceof Theme theme) {
                NativeWindow.applyTheme(stage, theme);
            }
        });
    }

    private static Optional<ButtonType> ask(Scene owner, String title, String message, ButtonType... buttons) {
        Alert a = new Alert(Alert.AlertType.NONE, message, buttons);
        a.setTitle(title);
        style(a, owner);
        return a.showAndWait();
    }

    public static boolean confirm(Scene owner, String title, String message, String yes) {
        ButtonType ok = new ButtonType(yes, ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("Abbrechen", ButtonData.CANCEL_CLOSE);
        return ask(owner, title, message, ok, cancel).filter(b -> b == ok).isPresent();
    }

    public static SaveChoice askSave(Scene owner, String name) {
        ButtonType save = new ButtonType("Speichern", ButtonData.YES);
        ButtonType discard = new ButtonType("Verwerfen", ButtonData.NO);
        ButtonType cancel = new ButtonType("Abbrechen", ButtonData.CANCEL_CLOSE);
        ButtonType choice = ask(owner, "Ungespeicherte Änderungen", "Änderungen an " + name + " speichern?",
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
}
