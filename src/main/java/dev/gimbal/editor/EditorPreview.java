package dev.gimbal.editor;

import dev.gimbal.core.Settings;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ui.Ui;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.LineNumberFactory;

import java.nio.file.Path;

/** Kleiner Editor fuer die Einstellungen, in dem man Schrift, Umbruch, Einrueckung und Klammern gleich ausprobieren kann. */
public final class EditorPreview extends StackPane {
    private static final double HEIGHT = 200;
    /** Ein Tabulator steht fuer eine Ebene Einrueckung. */
    private static final String SAMPLE = """
            class Greeter {
            \t// A long comment shows what word wrap does: without it the line runs out of view, with it the text continues in the next line.
            \tString greet(String name) {
            \t\tif (name.isBlank()) return "Hello!";
            \t\treturn "Hello, " + name + "!";
            \t}
            }
            """;

    private final AppContext app;
    private final CodeArea area = new dev.gimbal.ui.PlainCodeArea();
    private final Highlighter highlighter;
    private final TypingAssist typing;
    private String indent = "";

    public EditorPreview(AppContext app) {
        this.app = app;
        Language java = app.languages.of(Path.of("Greeter.java"));
        highlighter = new Highlighter(java);
        typing = new TypingAssist(area, java, () -> app.prefs().editor);
        area.getStyleClass().add("code-area");
        area.setParagraphGraphicFactory(LineNumberFactory.get(area));
        area.setFocusTraversable(false); // mit Tab kaeme man sonst hinein, aber nicht wieder heraus
        area.setAccessibleText("Preview of the editor");
        area.plainTextChanges().subscribe(c -> highlight());
        area.addEventFilter(KeyEvent.KEY_PRESSED, this::onKeyPressed);
        area.addEventFilter(KeyEvent.KEY_TYPED, e -> {
            if (typing.typed(e)) e.consume();
        });
        getStyleClass().add("settings-preview");
        getChildren().add(new VirtualizedScrollPane<>(area));
        setMinHeight(HEIGHT);
        setPrefHeight(HEIGHT);
        setMaxHeight(HEIGHT);
        Ui.whileShown(this, () -> {
            apply();
            return app.settings.onChange(s -> apply());
        });
    }

    private void apply() {
        EditorStyle.apply(area, app.prefs());
        Settings.Editor e = app.prefs().editor;
        String unit = e.insertSpaces ? " ".repeat(e.tabSize) : "\t";
        if (unit.equals(indent)) return; // Getipptes bleibt stehen, solange die Einrueckung gleich bleibt
        indent = unit;
        area.replaceText(SAMPLE.replace("\t", unit).stripTrailing());
        area.getUndoManager().forgetHistory();
        area.moveTo(0);
        area.showParagraphAtTop(0);
    }

    private void highlight() {
        if (area.getLength() > 0) area.setStyleSpans(0, highlighter.highlight(area.getText()));
    }

    private void onKeyPressed(KeyEvent e) {
        if (e.isControlDown() || e.isAltDown()) return;
        KeyCode c = e.getCode();
        if (c == KeyCode.ENTER) typing.newLine();
        else if (c == KeyCode.TAB) typing.indent(e.isShiftDown());
        else if (c != KeyCode.BACK_SPACE || !typing.deletePair()) return;
        e.consume();
    }
}
