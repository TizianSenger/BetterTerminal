package dev.nox.editor;

import dev.nox.ui.Ui;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.stage.Popup;
import org.fxmisc.richtext.CodeArea;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Vorschlagsliste am Cursor. Woher die Vorschlaege kommen, ist ihr egal. */
final class CompletionPopup {
    private static final Pattern WORD = Pattern.compile("[\\p{L}_$][\\p{L}\\p{N}_$]{2,}+");
    private static final double ROW = 25;

    /**
     * @param kind   ein Buchstabe, z. B. "m" fuer Methode
     * @param accept null = einfach das Wort einsetzen
     */
    record Proposal(String label, String detail, String kind, Runnable accept) {}

    private final CodeArea area;
    private final ListView<Proposal> list = new ListView<>();
    private final Popup popup = new Popup();

    CompletionPopup(CodeArea area) {
        this.area = area;
        list.getStyleClass().add("completion-list");
        list.setFocusTraversable(false);
        list.setPrefWidth(520);
        list.setFixedCellSize(ROW);
        list.setCellFactory(l -> new Cell());
        list.addEventHandler(MouseEvent.MOUSE_CLICKED, e -> accept());
        popup.getContent().add(list);
        popup.setAutoHide(true);
        popup.setConsumeAutoHidingEvents(false);
    }

    boolean isShowing() {
        return popup.isShowing();
    }

    void hide() {
        popup.hide();
    }

    void show(List<Proposal> proposals) {
        Optional<Bounds> caret = area.getCaretBounds();
        if (proposals.isEmpty() || caret.isEmpty()) {
            hide();
            return;
        }
        list.getItems().setAll(proposals);
        list.getSelectionModel().select(0);
        list.scrollTo(0);
        list.setPrefHeight(Math.min(10, proposals.size()) * ROW + 4);
        // Steht der Cursor weit unten, klappt die Liste nach oben auf.
        double height = list.getPrefHeight();
        double bottom = area.getScene().getWindow().getY() + area.getScene().getWindow().getHeight();
        boolean above = caret.get().getMaxY() + height + 8 > bottom;
        popup.show(area, caret.get().getMinX() - 30, above ? caret.get().getMinY() - height - 4 : caret.get().getMaxY() + 3);
    }

    /** Tasten, solange die Liste offen ist. True = verbraucht. */
    boolean handle(KeyEvent e) {
        if (!popup.isShowing()) return false;
        int i = list.getSelectionModel().getSelectedIndex();
        switch (e.getCode()) {
            case DOWN -> select(i + 1);
            case UP -> select(i - 1);
            case PAGE_DOWN -> select(Math.min(i + 9, list.getItems().size() - 1));
            case PAGE_UP -> select(Math.max(i - 9, 0));
            case ENTER, TAB -> accept();
            case ESCAPE -> hide();
            case LEFT, RIGHT, HOME, END -> {
                hide();
                return false;
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private void select(int i) {
        int n = Math.floorMod(i, list.getItems().size());
        list.getSelectionModel().select(n);
        list.scrollTo(Math.max(0, n - 4));
    }

    private void accept() {
        Proposal p = list.getSelectionModel().getSelectedItem();
        hide();
        if (p == null) return;
        if (p.accept != null) {
            p.accept.run();
            return;
        }
        int caret = area.getCaretPosition();
        area.replaceText(caret - prefix().length(), caret, p.label);
    }

    static boolean isWordPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

    /** Das angefangene Wort links vom Cursor. */
    String prefix() {
        int caret = area.getCaretPosition();
        String before = area.getText(Math.max(0, caret - 100), caret);
        int i = before.length();
        while (i > 0 && isWordPart(before.charAt(i - 1))) i--;
        return before.substring(i);
    }

    /** Ersatz ohne Sprachserver: Woerter aus der Datei, naechstgelegene zuerst, dann Schluesselwoerter. */
    static List<Proposal> words(String prefix, String text, int caret, List<String> keywords) {
        if (prefix.isEmpty()) return List.of();
        String p = prefix.toLowerCase();
        record Hit(String word, int distance) {}
        List<Hit> hits = new ArrayList<>();
        Matcher m = WORD.matcher(text).region(Math.max(0, caret - 200_000), Math.min(text.length(), caret + 200_000));
        while (m.find()) {
            if (m.start() <= caret && caret <= m.end()) continue;
            String w = m.group();
            if (w.length() > prefix.length() && w.toLowerCase().startsWith(p)) hits.add(new Hit(w, Math.abs(m.start() - caret)));
        }
        hits.sort(Comparator.comparingInt(Hit::distance));
        Set<String> words = new LinkedHashSet<>();
        for (Hit h : hits) words.add(h.word);
        List<Proposal> result = new ArrayList<>(words.stream().limit(30).map(w -> new Proposal(w, "", "", null)).toList());
        for (String k : keywords) {
            if (k.length() > prefix.length() && k.toLowerCase().startsWith(p) && !words.contains(k)) result.add(new Proposal(k, "", "k", null));
        }
        return result;
    }

    private static final class Cell extends ListCell<Proposal> {
        private final Label kind = Ui.label("", "kind");
        private final Label name = Ui.label("", "proposal");
        private final Label detail = Ui.label("", "proposal-detail");
        private final HBox box = new HBox(8, kind, name, Ui.spacer(), detail);

        Cell() {
            box.setAlignment(Pos.CENTER_LEFT);
            box.setPrefWidth(0);
            name.setMinWidth(0);
            detail.setMaxWidth(190);
            kind.setMinWidth(14);
        }

        @Override
        protected void updateItem(Proposal p, boolean empty) {
            super.updateItem(p, empty);
            if (empty || p == null) {
                setGraphic(null);
                return;
            }
            kind.setText(p.kind);
            kind.getStyleClass().setAll("label", "kind", "kind-" + (p.kind.isEmpty() ? "none" : p.kind));
            name.setText(p.label);
            detail.setText(p.detail);
            setGraphic(box);
        }
    }
}
