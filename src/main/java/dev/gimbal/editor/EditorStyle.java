package dev.gimbal.editor;

import dev.gimbal.core.Settings;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import org.fxmisc.richtext.CodeArea;

/** Schrift, Umbruch und Tabulatorbreite aus den Einstellungen, fuer den Editor und seine Vorschau. */
final class EditorStyle {
    private EditorStyle() {}

    static void apply(CodeArea area, Settings s) {
        area.setStyle("-fx-font-family:\"" + s.terminal.fontFamily.replace("\"", "") + "\";-fx-font-size:" + s.editor.fontSize + "px;");
        area.setWrapText(s.editor.wordWrap);
        // Die Tabulatorbreite wird nicht vererbt, deshalb reicht setStyle dafuer nicht
        Text sample = new Text("0");
        sample.setFont(Font.font(s.terminal.fontFamily, s.editor.fontSize));
        double width = Math.round(sample.getLayoutBounds().getWidth());
        // Der Cursor ist ein Strich; als Block fuer den Vim-Modus wird er so breit wie ein Zeichen
        String tabs = "data:text/css,.code-area%20.text%7B-fx-tab-size:" + s.editor.tabSize + ";%7D.vim-block%20.caret%7B-fx-stroke-width:" + width
                + ";-fx-translate-x:" + width / 2 + ";-fx-opacity:0.55;-fx-stroke-line-cap:butt;%7D.vim-block.vim-behind%20.caret%7B-fx-translate-x:" + -width / 2 + ";%7D";
        if (!area.getStylesheets().contains(tabs)) area.getStylesheets().setAll(tabs);
    }
}
