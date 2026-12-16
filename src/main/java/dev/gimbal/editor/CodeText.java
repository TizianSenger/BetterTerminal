package dev.gimbal.editor;

import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import org.fxmisc.richtext.model.StyleSpan;

import java.util.Collection;

/** Eingefaerbter Quelltext zum Anzeigen, ohne Editor drumherum. */
final class CodeText {
    private CodeText() {}

    static TextFlow flow(Language language, String code) {
        TextFlow flow = new TextFlow();
        flow.getStyleClass().add("code-flow");
        int at = 0;
        for (StyleSpan<Collection<String>> span : new Highlighter(language).highlight(code)) {
            if (span.getLength() == 0) continue;
            Text t = new Text(code.substring(at, at + span.getLength()));
            t.getStyleClass().add("code-flow-text");
            t.getStyleClass().addAll(span.getStyle());
            flow.getChildren().add(t);
            at += span.getLength();
        }
        return flow;
    }
}
