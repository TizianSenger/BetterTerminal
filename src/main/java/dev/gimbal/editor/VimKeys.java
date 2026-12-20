package dev.gimbal.editor;

import dev.gimbal.ext.AppContext;
import dev.gimbal.ui.Ui;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.fxmisc.richtext.CodeArea;

import java.util.Map;
import java.util.Set;

/** Verbindet {@link Vim} mit dem Editor: Tasten hinein, Aenderungen, Cursor und Anzeige heraus. */
final class VimKeys implements Vim.Host {
    private static final Map<KeyCode, String> SPECIAL = Map.ofEntries(
            Map.entry(KeyCode.ENTER, "<CR>"), Map.entry(KeyCode.BACK_SPACE, "<BS>"), Map.entry(KeyCode.DELETE, "<Del>"),
            Map.entry(KeyCode.LEFT, "<Left>"), Map.entry(KeyCode.RIGHT, "<Right>"), Map.entry(KeyCode.UP, "<Up>"),
            Map.entry(KeyCode.DOWN, "<Down>"), Map.entry(KeyCode.HOME, "<Home>"), Map.entry(KeyCode.END, "<End>"),
            Map.entry(KeyCode.PAGE_UP, "<C-b>"), Map.entry(KeyCode.PAGE_DOWN, "<C-f>"), Map.entry(KeyCode.INSERT, "<Insert>"));
    /** Mit Strg; alles andere bleibt bei Gimbal, etwa Strg+S, Strg+C und Strg+V. */
    private static final Set<KeyCode> NORMAL = Set.of(KeyCode.D, KeyCode.U, KeyCode.F, KeyCode.B, KeyCode.E, KeyCode.Y,
            KeyCode.R, KeyCode.O, KeyCode.I, KeyCode.W, KeyCode.A, KeyCode.X, KeyCode.V, KeyCode.Q);
    private static final Set<KeyCode> VISUAL = Set.of(KeyCode.D, KeyCode.U, KeyCode.F, KeyCode.B, KeyCode.E, KeyCode.Y, KeyCode.V, KeyCode.Q);

    private final AppContext app;
    private final EditorTab tab;
    private final CodeArea area;
    private final TypingAssist typing;
    private final Vim vim = new Vim(this);
    private final Label line = Ui.label("", "vim-line");
    private final ReadOnlyStringWrapper state = new ReadOnlyStringWrapper("");
    private boolean on;

    VimKeys(AppContext app, EditorTab tab, CodeArea area, TypingAssist typing) {
        this.app = app;
        this.tab = tab;
        this.area = area;
        this.typing = typing;
        line.setMaxWidth(Double.MAX_VALUE);
        line.managedProperty().bind(line.visibleProperty());
        changed();
    }

    void setOn(boolean now) {
        if (on == now) return;
        on = now;
        vim.reset();
        if (on) area.moveTo(VimText.clamp(text(), area.getCaretPosition()));
    }

    /** Zeile unter dem Text fuer ":" und "/". */
    Label line() {
        return line;
    }

    /** Modus zum Anzeigen, danach angefangene Befehle; leer = ausgeschaltet. */
    ReadOnlyStringProperty state() {
        return state.getReadOnlyProperty();
    }

    /** Ob Vim diese Tastenkombination braucht, bevor Gimbals eigene Kuerzel dran sind. */
    boolean wants(KeyEvent e) {
        if (!on || !area.isFocused() || !e.isControlDown() || e.isAltDown() || e.isShiftDown() || e.isMetaDown()) return false;
        KeyCode c = e.getCode();
        return c == KeyCode.OPEN_BRACKET || switch (vim.mode()) {
            case NORMAL -> NORMAL.contains(c) || "<C-w>".equals(vim.pendingKeys()) && (c == KeyCode.H || c == KeyCode.L);
            case VISUAL, VISUAL_LINE, VISUAL_BLOCK -> VISUAL.contains(c);
            case INSERT, REPLACE -> c == KeyCode.W;
            case COMMAND -> c == KeyCode.U || c == KeyCode.V;
        };
    }

    /** @return true, wenn die Taste erledigt ist */
    boolean pressed(KeyEvent e) {
        if (!on) return false;
        KeyCode c = e.getCode();
        if (c == KeyCode.ESCAPE || wants(e) && c == KeyCode.OPEN_BRACKET) {
            vim.key("<Esc>");
            return true;
        }
        if (wants(e)) {
            if (vim.mode() == Vim.Mode.COMMAND && c == KeyCode.V) clipboard().lines().findFirst().ifPresent(s -> s.chars().forEach(x -> vim.key(String.valueOf((char) x))));
            else vim.key("<C-" + c.getName().toLowerCase(java.util.Locale.ROOT) + ">");
            return true;
        }
        if (e.isControlDown() || e.isAltDown() || e.isMetaDown()) return false;
        String special = SPECIAL.get(c);
        if (vim.typing()) {
            if (special != null) vim.key(special); // nur zum Mithoeren fuer Makros
            return false;
        }
        if (c == KeyCode.TAB) {
            if (vim.mode() == Vim.Mode.NORMAL) vim.key("<C-i>");
            return true;
        }
        // Umschalt+Pfeil markiert wie gewohnt, Vim uebernimmt die Auswahl danach
        if (special == null || e.isShiftDown() && c.isNavigationKey()) return false;
        vim.key(special);
        return true;
    }

    /** @return true, wenn das Zeichen ein Befehl war und nicht getippt werden soll */
    boolean typed(KeyEvent e) {
        if (!on) return false;
        boolean insert = vim.typing();
        if (!insert && vim.mode() == Vim.Mode.NORMAL && vim.pendingKeys().isEmpty()
                && ("j".equals(e.getCharacter()) && tab.stepOverFold(1) || "k".equals(e.getCharacter()) && tab.stepOverFold(-1))) return true;
        if (TypingAssist.isText(e)) vim.key(e.getCharacter());
        return !insert;
    }

    boolean idle() {
        return !on || vim.mode() == Vim.Mode.NORMAL && vim.pendingKeys().isEmpty();
    }

    // ---------------------------------------------------------------- Was Vim vom Editor braucht

    @Override
    public String text() { return area.getText(); }

    @Override
    public int caret() { return area.getCaretPosition(); }

    @Override
    public int selectionStart() { return area.getSelection().getStart(); }

    @Override
    public int selectionEnd() { return area.getSelection().getEnd(); }

    private int inside(int p) {
        return Math.max(0, Math.min(p, area.getLength()));
    }

    @Override
    public void move(int caret) {
        area.getStyleClass().remove("vim-behind");
        area.moveTo(inside(caret));
        area.requestFollowCaret();
    }

    @Override
    public void select(int from, int to) {
        // Nach vorn markiert steht der Cursor hinter dem letzten Zeichen, der Block gehoert darauf
        area.getStyleClass().remove("vim-behind");
        if (to > from) area.getStyleClass().add("vim-behind");
        area.selectRange(inside(from), inside(to));
        area.requestFollowCaret();
    }

    @Override
    public void replace(int start, int end, String text) {
        if (!area.isEditable()) return;
        area.getUndoManager().preventMerge(); // jeder Befehl ist ein eigener Schritt
        area.replaceText(inside(start), inside(end), text);
        area.getUndoManager().preventMerge();
    }

    @Override
    public void type(String key) {
        if (!area.isEditable()) return;
        switch (key) {
            case "<CR>" -> typing.newLine();
            case "<BS>" -> {
                if (!typing.deletePair()) area.deletePreviousChar();
            }
            case "<Del>" -> area.deleteNextChar();
            case "<Left>" -> move(caret() - 1);
            case "<Right>" -> move(caret() + 1);
            default -> {
                if (key.length() == 1 && !typing.typePair(key.charAt(0))) area.replaceSelection(key);
            }
        }
    }

    @Override
    public boolean undo() { return area.isEditable() && area.getUndoManager().undo(); }

    @Override
    public boolean redo() { return area.isEditable() && area.getUndoManager().redo(); }

    @Override
    public int[] visibleLines() {
        if (area.getVisibleParagraphs().isEmpty()) return new int[]{area.getCurrentParagraph(), area.getCurrentParagraph()};
        return new int[]{area.firstVisibleParToAllParIndex(), area.lastVisibleParToAllParIndex()};
    }

    @Override
    public void scroll(String where) {
        int now = area.getCurrentParagraph();
        double step = app.prefs().editor.fontSize * 1.4;
        switch (where) {
            case "top" -> area.showParagraphAtTop(now);
            case "center" -> area.showParagraphAtCenter(now);
            case "bottom" -> area.showParagraphAtBottom(now);
            case "up" -> area.scrollYBy(-step);
            default -> area.scrollYBy(step);
        }
    }

    @Override
    public String clipboard() {
        String s = Clipboard.getSystemClipboard().getString();
        return s == null ? "" : s;
    }

    @Override
    public void clipboard(String text) { Ui.copy(text); }

    @Override
    public String indentUnit() { return typing.indentUnit(); }

    @Override
    public int tabSize() { return app.prefs().editor.tabSize; }

    @Override
    public void comment(int start, int end) {
        area.selectRange(inside(start), inside(end));
        typing.toggleComment();
    }

    /** Erst nach der Taste: Befehle duerfen den Tab wechseln oder schliessen. */
    @Override
    public void run(String command) { Platform.runLater(() -> app.commands.run(command)); }

    @Override
    public boolean save() { return tab.save(); }

    @Override
    public void close(boolean discard) { Platform.runLater(() -> tab.close(discard)); }

    @Override
    public void open(String path) {
        Platform.runLater(() -> {
            try {
                app.workspace().openFile(tab.file().resolveSibling(path).normalize());
            } catch (java.nio.file.InvalidPathException e) {
                app.workspace().toast("Not a valid path: " + path, dev.gimbal.ext.Workspace.Tone.WARNING);
            }
        });
    }

    /** Zusaetzliche Auswahlen fuer die Blockauswahl; der Editor selbst kennt nur einen zusammenhaengenden Bereich. */
    private final java.util.List<org.fxmisc.richtext.Selection<?, ?, ?>> block = new java.util.ArrayList<>();

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void showBlock(java.util.List<int[]> parts) {
        for (org.fxmisc.richtext.Selection s : block) {
            area.removeSelection(s);
            s.dispose();
        }
        block.clear();
        for (int[] p : parts) {
            int from = inside(p[0]);
            int to = inside(Math.max(p[1], p[0]));
            org.fxmisc.richtext.SelectionImpl s = new org.fxmisc.richtext.SelectionImpl("vim-column-" + block.size(), area,
                    path -> ((org.fxmisc.richtext.SelectionPath) path).getStyleClass().add("vim-column"));
            if (!area.addSelection(s)) continue;
            s.selectRange(from, to);
            block.add(s);
        }
    }

    @Override
    public void changed() {
        String text = on ? vim.commandLine() : "";
        line.setText(text);
        line.setVisible(!text.isEmpty());
        String mode = vim.mode() == Vim.Mode.VISUAL_LINE ? "V-LINE" : vim.mode() == Vim.Mode.VISUAL_BLOCK ? "V-BLOCK" : vim.mode().name();
        state.set(on ? (mode + " " + vim.pendingKeys()).strip() : "");
        area.getStyleClass().remove("vim-block");
        if (on && !vim.typing()) area.getStyleClass().add("vim-block");
    }
}
