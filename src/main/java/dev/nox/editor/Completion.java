package dev.nox.editor;

import javafx.animation.PauseTransition;
import javafx.geometry.Bounds;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.stage.Popup;
import javafx.util.Duration;
import org.fxmisc.richtext.CodeArea;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Wortvorschlaege aus der Datei und den Schluesselwoertern der Sprache. */
final class Completion {
    private static final Pattern WORD = Pattern.compile("[\\p{L}_$][\\p{L}\\p{N}_$]{2,}+");
    private static final int AUTO_MIN = 3;

    private final CodeArea area;
    private final List<String> keywords;
    private final ListView<String> list = new ListView<>();
    private final Popup popup = new Popup();
    private final PauseTransition delay = new PauseTransition(Duration.millis(140));
    private boolean explicit;

    Completion(CodeArea area, List<String> keywords) {
        this.area = area;
        this.keywords = keywords;
        list.getStyleClass().add("completion-list");
        list.setFocusTraversable(false);
        list.setPrefWidth(300);
        list.setFixedCellSize(28);
        list.addEventHandler(MouseEvent.MOUSE_CLICKED, e -> accept());
        popup.getContent().add(list);
        popup.setAutoHide(true);
        delay.setOnFinished(e -> update());
        area.focusedProperty().addListener((o, a, focused) -> {
            if (!focused) hide();
        });
    }

    void show() {
        explicit = true;
        update();
    }

    void scheduleAfterTyping(char c) {
        explicit = false;
        if (isWordPart(c)) delay.playFromStart();
        else hide();
    }

    void hide() {
        delay.stop();
        popup.hide();
    }

    /** Tasten, solange die Liste offen ist. True = verbraucht. */
    boolean handle(KeyEvent e) {
        if (!popup.isShowing()) return false;
        int i = list.getSelectionModel().getSelectedIndex();
        switch (e.getCode()) {
            case DOWN -> select(i + 1);
            case UP -> select(i - 1);
            case ENTER, TAB -> accept();
            case ESCAPE -> hide();
            case LEFT, RIGHT, HOME, END, PAGE_UP, PAGE_DOWN -> {
                hide();
                return false;
            }
            default -> {
                if (e.getCode() == KeyCode.BACK_SPACE) delay.playFromStart();
                return false;
            }
        }
        return true;
    }

    private void select(int i) {
        int n = Math.floorMod(i, list.getItems().size());
        list.getSelectionModel().select(n);
        list.scrollTo(Math.max(0, n - 3));
    }

    private static boolean isWordPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

    private String prefix() {
        int caret = area.getCaretPosition();
        String before = area.getText(Math.max(0, caret - 80), caret);
        int i = before.length();
        while (i > 0 && isWordPart(before.charAt(i - 1))) i--;
        return before.substring(i);
    }

    private void update() {
        String prefix = prefix();
        if (prefix.isEmpty() || !explicit && prefix.length() < AUTO_MIN) {
            hide();
            return;
        }
        List<String> hits = suggest(prefix, area.getText(), area.getCaretPosition(), keywords);
        if (hits.isEmpty()) {
            hide();
            return;
        }
        list.getItems().setAll(hits);
        list.getSelectionModel().select(0);
        list.setPrefHeight(Math.min(8, hits.size()) * 28 + 10);
        Optional<Bounds> caret = area.getCaretBounds();
        if (caret.isEmpty()) return;
        popup.show(area, caret.get().getMinX(), caret.get().getMaxY() + 4);
    }

    /** Naechstgelegene Woerter zuerst, das gerade getippte selbst nicht. */
    static List<String> suggest(String prefix, String text, int caret, List<String> keywords) {
        String p = prefix.toLowerCase();
        record Hit(String word, int distance) {}
        List<Hit> hits = new java.util.ArrayList<>();
        int from = Math.max(0, caret - 200_000);
        Matcher m = WORD.matcher(text).region(from, Math.min(text.length(), caret + 200_000));
        while (m.find()) {
            if (m.start() <= caret && caret <= m.end()) continue;
            String w = m.group();
            if (w.length() > prefix.length() && w.toLowerCase().startsWith(p)) {
                hits.add(new Hit(w, Math.abs(m.start() - caret)));
            }
        }
        hits.sort(java.util.Comparator.comparingInt(Hit::distance));
        Set<String> result = new LinkedHashSet<>();
        for (Hit h : hits) result.add(h.word);
        for (String k : keywords) if (k.length() > prefix.length() && k.toLowerCase().startsWith(p)) result.add(k);
        return result.stream().limit(30).toList();
    }

    private void accept() {
        String word = list.getSelectionModel().getSelectedItem();
        hide();
        if (word == null) return;
        int caret = area.getCaretPosition();
        area.replaceText(caret - prefix().length(), caret, word);
    }
}
