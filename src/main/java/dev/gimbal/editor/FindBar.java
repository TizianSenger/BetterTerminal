package dev.gimbal.editor;

import dev.gimbal.core.Texts;
import dev.gimbal.ui.Ui;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import org.fxmisc.richtext.CodeArea;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Suchen und Ersetzen im Editor. */
final class FindBar extends VBox {
    private final CodeArea area;
    private final TextField query = new TextField();
    private final TextField replacement = new TextField();
    private final ToggleButton caseSensitive = new ToggleButton("Aa");
    private final Label count = Ui.label("", "muted");
    private final HBox replaceRow;

    FindBar(CodeArea area, Runnable onClose) {
        super(6);
        this.area = area;
        getStyleClass().add("find-bar");
        query.setPromptText("Find");
        replacement.setPromptText("Replace with");
        query.setPrefColumnCount(26);
        replacement.setPrefColumnCount(26);
        caseSensitive.getStyleClass().add("icon-button");
        caseSensitive.setTooltip(Ui.tooltip("Match case"));
        count.setMinWidth(90);

        Runnable close = () -> {
            onClose.run();
            area.requestFocus();
        };
        HBox findRow = new HBox(6, query, caseSensitive, count,
                Ui.iconButton("fth-chevron-up", "Previous match (Shift+Enter)", () -> find(false)),
                Ui.iconButton("fth-chevron-down", "Next match (Enter)", () -> find(true)),
                Ui.spacer(), Ui.iconButton("fth-x", "Close (Esc)", close));
        findRow.setAlignment(Pos.CENTER_LEFT);
        replaceRow = new HBox(6, replacement, Ui.button("Replace", null, this::replace),
                Ui.button("Replace all", null, this::replaceAll));
        replaceRow.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(findRow, replaceRow);

        query.textProperty().addListener((o, a, b) -> {
            area.moveTo(area.getSelection().getStart());
            find(true);
        });
        caseSensitive.selectedProperty().addListener((o, a, b) -> updateCount());
        query.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) find(!e.isShiftDown());
        });
        replacement.setOnAction(e -> replace());
        setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) close.run();
        });
    }

    void open(String selection, boolean replace) {
        replaceRow.setVisible(replace);
        replaceRow.setManaged(replace);
        if (!selection.isEmpty() && !selection.contains("\n")) query.setText(selection);
        query.requestFocus();
        query.selectAll();
        updateCount();
    }

    private Pattern pattern() {
        int flags = caseSensitive.isSelected() ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        return Pattern.compile(Pattern.quote(query.getText()), flags);
    }

    private void find(boolean forward) {
        if (query.getText().isEmpty()) {
            count.setText("");
            return;
        }
        Matcher m = pattern().matcher(area.getText());
        int start = -1;
        int end = -1;
        if (forward) {
            int from = area.getSelection().getLength() > 0 ? area.getSelection().getEnd() : area.getCaretPosition();
            if (m.find(from) || m.find(0)) {
                start = m.start();
                end = m.end();
            }
        } else {
            int before = area.getSelection().getStart();
            int lastStart = -1;
            int lastEnd = -1;
            while (m.find()) {
                if (m.start() < before) {
                    start = m.start();
                    end = m.end();
                }
                lastStart = m.start();
                lastEnd = m.end();
            }
            if (start < 0) {
                start = lastStart;
                end = lastEnd;
            }
        }
        if (start >= 0) {
            area.selectRange(start, end);
            area.requestFollowCaret();
        }
        updateCount();
    }

    private void updateCount() {
        if (query.getText().isEmpty()) {
            count.setText("");
            return;
        }
        Matcher m = pattern().matcher(area.getText());
        int total = 0;
        int current = 0;
        while (m.find()) {
            total++;
            if (m.start() == area.getSelection().getStart() && m.end() == area.getSelection().getEnd()) current = total;
        }
        count.setText(total == 0 ? "No matches" : current == 0 ? Texts.count(total, "match", "matches") : current + " of " + total);
    }

    private void replace() {
        if (query.getText().isEmpty()) return;
        if (pattern().matcher(area.getSelectedText()).matches()) area.replaceSelection(replacement.getText());
        find(true);
    }

    private void replaceAll() {
        if (query.getText().isEmpty()) return;
        Matcher m = pattern().matcher(area.getText());
        List<int[]> hits = new ArrayList<>();
        while (m.find()) hits.add(new int[]{m.start(), m.end()});
        if (!hits.isEmpty()) {
            int line = area.getCurrentParagraph();
            int first = area.getVisibleParagraphs().isEmpty() ? line : area.firstVisibleParToAllParIndex();
            // Jede Stelle fuer sich, aber als ein Schritt: Den ganzen Text zu ersetzen, schoebe Haltepunkte dazwischen zusammen
            var change = area.createMultiChange(hits.size());
            for (int i = hits.size() - 1; i >= 0; i--) change.replaceTextAbsolutely(hits.get(i)[0], hits.get(i)[1], replacement.getText());
            change.commit();
            area.moveTo(Math.min(line, area.getParagraphs().size() - 1), 0);
            area.showParagraphAtTop(Math.min(first, area.getParagraphs().size() - 1)); // sonst springt die Ansicht ans Ende
        }
        updateCount();
    }
}
