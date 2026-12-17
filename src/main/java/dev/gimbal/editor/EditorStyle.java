package dev.gimbal.editor;

import dev.gimbal.core.Settings;
import org.fxmisc.richtext.CodeArea;

/** Schrift, Umbruch und Tabulatorbreite aus den Einstellungen, fuer den Editor und seine Vorschau. */
final class EditorStyle {
    private EditorStyle() {}

    static void apply(CodeArea area, Settings s) {
        area.setStyle("-fx-font-family:\"" + s.terminal.fontFamily.replace("\"", "") + "\";-fx-font-size:" + s.editor.fontSize + "px;");
        area.setWrapText(s.editor.wordWrap);
        // Die Tabulatorbreite wird nicht vererbt, deshalb reicht setStyle dafuer nicht
        String tabs = "data:text/css,.code-area%20.text%7B-fx-tab-size:" + s.editor.tabSize + ";%7D";
        if (!area.getStylesheets().contains(tabs)) area.getStylesheets().setAll(tabs);
    }
}
