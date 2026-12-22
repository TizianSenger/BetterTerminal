package dev.gimbal.editor;

import dev.gimbal.core.TextChange;
import dev.gimbal.core.TextFile;
import dev.gimbal.core.Texts;
import java.util.Locale;
import dev.gimbal.core.Async;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.lsp.LspService.Need;
import dev.gimbal.lsp.LspService.Support;
import dev.gimbal.lsp.LspService;
import dev.gimbal.lsp.LspSession;
import dev.gimbal.lsp.TextEdits;
import dev.gimbal.ui.PaletteItem;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.collections.MapChangeListener;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.stage.Popup;
import javafx.util.Duration;
import org.eclipse.lsp4j.CodeAction;
import org.eclipse.lsp4j.CodeActionKind;
import org.eclipse.lsp4j.Command;
import org.eclipse.lsp4j.CompletionItem;
import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.DiagnosticSeverity;
import org.eclipse.lsp4j.DocumentSymbol;
import org.eclipse.lsp4j.InsertTextFormat;
import org.eclipse.lsp4j.Location;
import org.eclipse.lsp4j.Position;
import org.eclipse.lsp4j.Range;
import org.eclipse.lsp4j.SignatureHelp;
import org.eclipse.lsp4j.SymbolInformation;
import org.eclipse.lsp4j.jsonrpc.messages.Either;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.event.MouseOverTextEvent;
import org.fxmisc.richtext.model.PlainTextChange;
import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.StyleSpansBuilder;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Verbindet einen Editor mit dem Sprachserver: Fehler, Vervollstaendigung, Erklaerungen, Navigation,
 * Umbenennen und Code-Aktionen. Ohne Server bleibt die einfache Wortvervollstaendigung.
 */
final class EditorIntelligence {
    /** Ein Fehler samt Textstelle. Die Stelle wandert beim Tippen mit, bis der Server neu geprueft hat. */
    private static final class Marker {
        final Diagnostic diagnostic;
        int start;
        int end;

        Marker(Diagnostic d, int start, int end) {
            diagnostic = d;
            this.start = start;
            this.end = end;
        }
    }

    private final AppContext app;
    private final EditorTab tab;
    private final CodeArea area;
    private final Path file;
    private final Language language;
    private final Runnable repaint;
    private final CompletionPopup completion;
    private final InfoPopup info = new InfoPopup();
    private final InfoPopup signature = new InfoPopup();
    private final PauseTransition syncDelay = new PauseTransition(Duration.millis(150));
    private final PauseTransition completionDelay = new PauseTransition(Duration.millis(60));
    private final List<Marker> markers = new ArrayList<>();
    private final ChangeListener<Number> stateListener = (o, a, b) -> connect();
    private final MapChangeListener<Path, List<Diagnostic>> diagnosticListener;
    private final Runnable unsubscribe;

    private Support support;
    private LspSession session;
    private boolean loaded;
    private boolean dirty;
    private long completionRun;
    private String trigger;
    private Runnable onSupportChanged = () -> {};

    EditorIntelligence(AppContext app, EditorTab tab, CodeArea area, Path file, Language language, Runnable repaint) {
        this.app = app;
        this.tab = tab;
        this.area = area;
        this.file = file;
        this.language = language;
        this.repaint = repaint;
        completion = new CompletionPopup(area);
        syncDelay.setOnFinished(e -> flush());
        completionDelay.setOnFinished(e -> requestCompletion(false));

        app.lsp.stateVersionProperty().addListener(stateListener);
        diagnosticListener = c -> {
            if (c.getKey().equals(file)) updateMarkers();
        };
        app.lsp.diagnostics().addListener(diagnosticListener);
        unsubscribe = app.settings.onChange(s -> connect());

        area.setMouseOverTextDelay(java.time.Duration.ofMillis(450));
        area.addEventHandler(MouseOverTextEvent.MOUSE_OVER_TEXT_BEGIN, this::onHover);
        area.addEventHandler(MouseOverTextEvent.MOUSE_OVER_TEXT_END, e -> info.hideSoon());
        area.plainTextChanges().subscribe(this::onTextChange);
        area.caretPositionProperty().addListener((o, a, b) -> {
            if (signature.isShowing() && !insideCall()) signature.hide();
        });
        area.focusedProperty().addListener((o, a, focused) -> {
            if (!focused) {
                completion.hide();
                signature.hide();
            }
        });
    }

    // ---------------------------------------------------------------- Verbindung

    /** @param seen false, wenn der Tab noch nie zu sehen war; dann wartet der Sprachserver bis dahin */
    void loaded(boolean seen) {
        loaded = true;
        dirty = true;
        if (!seen) return;
        connect();
        flush();
    }

    /** Sucht den passenden Server und meldet die Datei dort an. Mehrfach aufrufbar. */
    void connect() {
        if (!loaded) return;
        Support now = app.lsp.supportFor(file, language.id());
        support = now;
        if (now.session() != session) {
            if (session != null) session.close(file);
            session = now.session();
            if (session != null) {
                session.open(file, LspService.protocolId(language.id(), file), area.getText());
                dirty = false;
            }
            updateMarkers();
        }
        onSupportChanged.run();
    }

    Support support() {
        return support == null ? new Support(Need.NOTHING, null, null, null) : support;
    }

    void setOnSupportChanged(Runnable r) {
        onSupportChanged = r;
    }

    boolean available() {
        return session != null && session.state() != LspSession.State.FAILED;
    }

    /** Schickt ausstehende Aenderungen, damit eine Anfrage den aktuellen Text sieht. */
    private void flush() {
        syncDelay.stop();
        if (session == null || !dirty) return;
        dirty = false;
        session.change(file, area.getText());
    }

    private void onTextChange(PlainTextChange c) {
        if (!loaded) return;
        int from = c.getPosition();
        int removedEnd = from + c.getRemoved().length();
        int delta = c.getInserted().length() - c.getRemoved().length();
        for (Marker m : markers) {
            if (m.start >= removedEnd) m.start += delta;
            if (m.end >= removedEnd) m.end += delta;
        }
        markers.removeIf(m -> m.end <= m.start && !c.getRemoved().isEmpty());
        dirty = true;
        syncDelay.playFromStart();
        info.hide();
    }

    void saved() {
        flush();
        if (session != null) session.saved(file);
    }

    void dispose() {
        app.lsp.stateVersionProperty().removeListener(stateListener);
        app.lsp.diagnostics().removeListener(diagnosticListener);
        unsubscribe.run();
        hidePopups();
        if (session != null) session.close(file);
    }

    void hidePopups() {
        completion.hide();
        info.hide();
        signature.hide();
    }

    /** Ergebnis auf dem JavaFX-Thread verarbeiten; Fehler des Servers sind nur fuers Protokoll. */
    private <T> void then(CompletableFuture<T> f, Consumer<T> use) {
        f.whenComplete((r, t) -> Platform.runLater(() -> {
            if (t != null) java.util.logging.Logger.getLogger("dev.gimbal.lsp").log(java.util.logging.Level.FINE, "Anfrage fehlgeschlagen", t);
            else use.accept(r);
        }));
    }

    /** Wie {@link #then}, sagt dem Nutzer aber, wenn es nicht geklappt hat. */
    private <T> void thenOrTell(CompletableFuture<T> f, Consumer<T> use) {
        f.whenComplete((r, t) -> Platform.runLater(() -> {
            if (t == null) {
                use.accept(r);
                return;
            }
            Throwable cause = t instanceof java.util.concurrent.CompletionException && t.getCause() != null ? t.getCause() : t;
            app.workspace().toast(String.valueOf(cause.getMessage()), Tone.ERROR);
        }));
    }

    private boolean hasFocus() {
        return area.getScene() != null && area.getScene().getFocusOwner() == area;
    }

    private Position position(int offset) {
        return TextEdits.position(area.getText(), offset);
    }

    private boolean ready(String what) {
        if (available()) {
            flush();
            return true;
        }
        app.workspace().toast(what + " needs a running language server for " + language.name() + ".", Tone.INFO);
        return false;
    }

    // ---------------------------------------------------------------- Fehler und Warnungen

    private void updateMarkers() {
        markers.clear();
        String text = area.getText();
        List<Diagnostic> list = session == null ? List.of() : app.lsp.diagnostics().getOrDefault(file, List.of());
        for (Diagnostic d : list) {
            int start = TextEdits.offset(text, d.getRange().getStart());
            int end = TextEdits.offset(text, d.getRange().getEnd());
            if (end <= start) { // leere Stelle sichtbar machen, z. B. ein fehlendes Semikolon am Zeilenende
                end = Math.min(text.length(), start + 1);
                if (end <= start || text.charAt(start) == '\n') start = Math.max(0, start - 1);
            }
            markers.add(new Marker(d, start, Math.max(end, start)));
        }
        // Schwere Fehler zuletzt, damit sie beim Ueberlagern oben liegen
        markers.sort(Comparator.comparingInt((Marker m) -> severity(m.diagnostic).getValue()).reversed());
        repaint.run();
        onSupportChanged.run();
    }

    static DiagnosticSeverity severity(Diagnostic d) {
        return d.getSeverity() == null ? DiagnosticSeverity.Error : d.getSeverity();
    }

    static String message(Diagnostic d) {
        return d.getMessage().isLeft() ? d.getMessage().getLeft() : d.getMessage().getRight().getValue();
    }

    private static String style(Diagnostic d) {
        return switch (severity(d)) {
            case Error -> "diag-error";
            case Warning -> "diag-warning";
            default -> "diag-info";
        };
    }

    int count(DiagnosticSeverity s) {
        return (int) markers.stream().filter(m -> severity(m.diagnostic) == s).count();
    }

    /** Schwerster Eintrag einer Zeile fuer die Randmarkierung, null ohne. */
    String gutterStyle(int line) {
        int start = area.getAbsolutePosition(line, 0);
        int end = start + area.getParagraphLength(line);
        String found = null;
        for (Marker m : markers) if (m.start <= end && m.end >= start && m.start >= start) found = style(m.diagnostic);
        return found;
    }

    StyleSpans<Collection<String>> decorate(StyleSpans<Collection<String>> spans) {
        if (markers.isEmpty()) return spans;
        // Alle Stellen in einem Durchgang: Einzeln ueberlagert wuerden Tausende Warnungen das Tippen anhalten
        String[] at = new String[spans.length()];
        for (Marker m : markers) {
            int start = Math.min(m.start, at.length);
            Arrays.fill(at, start, Math.max(start, Math.min(m.end, at.length)), style(m.diagnostic));
        }
        StyleSpansBuilder<Collection<String>> b = new StyleSpansBuilder<>();
        if (at.length == 0) return spans;
        int from = 0;
        while (from < at.length) {
            int to = from + 1;
            while (to < at.length && Objects.equals(at[to], at[from])) to++;
            b.add(at[from] == null ? List.of() : List.of(at[from]), to - from);
            from = to;
        }
        return spans.overlay(b.create(), (x, y) -> {
            if (y.isEmpty()) return x;
            List<String> both = new ArrayList<>(x);
            both.addAll(y);
            return both;
        });
    }

    private List<Marker> at(int from, int to) {
        return markers.stream().filter(m -> m.start <= to && m.end >= from).toList();
    }

    // ---------------------------------------------------------------- Vervollstaendigung

    boolean handleKey(javafx.scene.input.KeyEvent e) {
        if (e.getCode() == KeyCode.ESCAPE && signature.isShowing()) {
            signature.hide();
            return true;
        }
        return completion.handle(e);
    }

    void completeNow() {
        requestCompletion(true);
    }

    /** Nach jedem getippten Zeichen. */
    void typed(char c) {
        if (available() && (c == '(' || c == ',')) Platform.runLater(this::requestSignature);
        if (c == ')') signature.hide();
        if (!app.prefs().editor.autoComplete) return;
        boolean isTrigger = available() && session.isCompletionTrigger(c);
        if (Character.isLetterOrDigit(c) || c == '_' || c == '$' || isTrigger) {
            trigger = isTrigger && !Character.isLetterOrDigit(c) ? String.valueOf(c) : null;
            completionDelay.playFromStart();
        } else {
            completionDelay.stop();
            completion.hide();
        }
    }

    void erased() {
        if (completion.isShowing()) completionDelay.playFromStart();
    }

    private void requestCompletion(boolean explicit) {
        String prefix = completion.prefix();
        String t = trigger;
        trigger = null;
        if (!explicit && t == null && (prefix.isEmpty() || !available() && prefix.length() < 3
                || Character.isDigit(prefix.charAt(0)) || inCommentOrString())) {
            completion.hide();
            return;
        }
        long run = ++completionRun;
        if (!available()) {
            completion.show(CompletionPopup.words(prefix, area.getText(), area.getCaretPosition(), language.keywords()));
            return;
        }
        flush();
        int caret = area.getCaretPosition();
        then(session.complete(file, position(caret), t), list -> {
            if (run != completionRun || area.getCaretPosition() != caret || !hasFocus()) return;
            List<CompletionItem> hits = fitting(list.getItems(), caret);
            int start = wordStart(caret);
            if (!hits.isEmpty() || start == caret) {
                show(hits);
                return;
            }
            // Manche Server (CSS) schlagen nur am Wortanfang vor und erwarten, dass der Editor weiterfiltert.
            then(session.complete(file, position(start), null), all -> {
                if (run == completionRun && area.getCaretPosition() == caret && hasFocus()) show(fitting(all.getItems(), caret));
            });
        });
    }

    private void show(List<CompletionItem> items) {
        completion.show(items.stream()
                .sorted(Comparator.comparing((CompletionItem i) -> i.getSortText() == null ? i.getLabel() : i.getSortText()))
                .limit(60).map(this::proposal).toList());
    }

    /** Vorschlaege, die zum schon Getippten passen. Was dazugehoert, sagt der Server: bei CSS etwa auch "@" und "-". */
    private List<CompletionItem> fitting(List<CompletionItem> items, int caret) {
        String text = area.getText();
        String word = completion.prefix();
        return items.stream().filter(i -> matches(filterText(i), typed(i, text, caret, word).toLowerCase(Locale.ROOT))).toList();
    }

    private static String typed(CompletionItem i, String text, int caret, String word) {
        if (i.getTextEdit() == null) return word;
        Range r = i.getTextEdit().isLeft() ? i.getTextEdit().getLeft().getRange() : i.getTextEdit().getRight().getInsert();
        int start = TextEdits.offset(text, r.getStart());
        return start <= caret ? text.substring(start, caret) : word;
    }

    private int wordStart(int caret) {
        String extra = "css".equals(language.id()) ? "@-" : "";
        String text = area.getText();
        int i = caret;
        while (i > 0 && (CompletionPopup.isWordPart(text.charAt(i - 1)) || extra.indexOf(text.charAt(i - 1)) >= 0)) i--;
        return i;
    }

    private static String filterText(CompletionItem i) {
        return i.getFilterText() != null ? i.getFilterText() : i.getLabel();
    }

    /** Wortanfang oder Anfangsbuchstaben wie "NPE" fuer NullPointerException. */
    static boolean matches(String candidate, String prefix) {
        if (candidate.toLowerCase(Locale.ROOT).startsWith(prefix)) return true;
        StringBuilder humps = new StringBuilder();
        for (int i = 0; i < candidate.length(); i++) {
            if (i == 0 || Character.isUpperCase(candidate.charAt(i))) humps.append(Character.toLowerCase(candidate.charAt(i)));
        }
        return prefix.length() > 1 && humps.toString().startsWith(prefix);
    }

    /** In Kommentaren und Zeichenketten nicht ungefragt vorschlagen. */
    private boolean inCommentOrString() {
        int caret = area.getCaretPosition();
        if (caret < 1 || caret > area.getLength()) return false;
        Collection<String> s = area.getStyleAtPosition(caret - 1);
        return s.contains("syn-comment") || s.contains("syn-string");
    }

    private CompletionPopup.Proposal proposal(CompletionItem i) {
        String kind = i.getKind() == null ? "" : switch (i.getKind()) {
            case Method, Function, Constructor -> "m";
            case Field, Property, EnumMember, Constant -> "f";
            case Variable, Value -> "v";
            case Class, Struct, Enum -> "C";
            case Interface -> "I";
            case Keyword -> "k";
            case Snippet -> "s";
            case Module -> "p";
            default -> "";
        };
        String detail = i.getLabelDetails() != null && i.getLabelDetails().getDescription() != null
                ? i.getLabelDetails().getDescription() : i.getDetail() == null ? "" : i.getDetail();
        // "Object.equals(Object obj) : boolean" steht links schon; interessant ist nur noch die Klasse.
        // clangd setzt vor Vorschlaege ein Leerzeichen oder einen Punkt als Platzhalter fuer Include-Hinweise
        return new CompletionPopup.Proposal(i.getLabel().strip().replaceFirst("^•", ""), detail.replaceFirst("\\.[\\w$]+\\(.*$", ""), kind, () -> accept(i));
    }

    private void accept(CompletionItem chosen) {
        int caret = area.getCaretPosition();
        then(session.resolve(chosen), item -> {
            if (area.getCaretPosition() != caret) return;
            String text = area.getText();
            int start = caret - completion.prefix().length();
            String insert = item.getInsertText() != null ? item.getInsertText() : item.getLabel();
            if (item.getTextEdit() != null) {
                boolean plain = item.getTextEdit().isLeft();
                insert = plain ? item.getTextEdit().getLeft().getNewText() : item.getTextEdit().getRight().getNewText();
                Range r = plain ? item.getTextEdit().getLeft().getRange() : item.getTextEdit().getRight().getInsert();
                start = Math.min(caret, TextEdits.offset(text, r.getStart()));
            }
            TextEdits.Snippet s = item.getInsertTextFormat() == InsertTextFormat.Snippet
                    ? TextEdits.snippet(insert.replace("\r\n", "\n")) : new TextEdits.Snippet(insert, insert.length(), insert.length());
            List<TextChange> all = new ArrayList<>(TextEdits.replacements(text,
                    item.getAdditionalTextEdits() == null ? List.of() : item.getAdditionalTextEdits()));
            int main = start;
            int shift = all.stream().filter(x -> x.start() <= main).mapToInt(x -> x.text().length() - (x.end() - x.start())).sum();
            all.add(new TextChange(start, caret, s.text()));
            all.sort(Comparator.comparingInt(TextChange::start).reversed());
            // Ein Schritt: Ctrl+Z nimmt das Wort samt dem dazu eingefuegten Import zurueck, nicht nur eins davon
            var change = area.createMultiChange(all.size());
            for (TextChange x : all) change.replaceTextAbsolutely(x.start(), x.end(), x.text());
            change.commit();
            area.selectRange(start + shift + s.from(), start + shift + s.to());
            area.requestFollowCaret();
            if (s.text().contains("(") && s.from() < s.text().length()) requestSignature();
        });
    }

    // ---------------------------------------------------------------- Erklaerungen

    private void onHover(MouseOverTextEvent e) {
        String expression = app.debug.paused() ? expressionAt(area.getText(), e.getCharacterIndex()) : "";
        if (expression.isEmpty()) {
            explain(e.getCharacterIndex(), e.getScreenPosition());
            return;
        }
        // Steht das Programm, zaehlt zuerst der Wert
        app.debug.evaluate(expression).thenAccept(v -> Platform.runLater(() -> {
            if (!area.isHover()) return;
            if (v.isPresent()) info.show(area, e.getScreenPosition(), List.of(v.get()), "", null);
            else explain(e.getCharacterIndex(), e.getScreenPosition());
        }));
    }

    /** Name unter der Maus samt dem, was davor steht: bei "gast.name" ueber "name" der ganze Ausdruck. */
    static String expressionAt(String text, int index) {
        int end = index;
        while (end < text.length() && CompletionPopup.isWordPart(text.charAt(end))) end++;
        int start = index;
        while (start > 0 && (CompletionPopup.isWordPart(text.charAt(start - 1)) || text.charAt(start - 1) == '.')) start--;
        return end == index ? "" : text.substring(start, end);
    }

    private void explain(int index, Point2D at) {
        List<String> problems = at(index, index).stream().map(m -> message(m.diagnostic)).distinct().toList();
        boolean fixable = !problems.isEmpty() && available();
        Runnable fix = fixable ? () -> {
            info.hide();
            area.moveTo(Math.min(index, area.getLength()));
            actions();
        } : null;
        if (!available()) {
            if (!problems.isEmpty()) info.show(area, at, problems, "", fix);
            return;
        }
        flush();
        if (!problems.isEmpty()) info.show(area, at, problems, "", fix);
        then(session.hover(file, position(index)), h -> {
            String doc = InfoPopup.text(h);
            if (doc.isBlank() || !area.isHover()) return;
            info.show(area, at, problems, doc, fix);
        });
    }

    private void requestSignature() {
        if (!available()) return;
        flush();
        int caret = area.getCaretPosition();
        then(session.signature(file, position(caret)), help -> {
            if (help == null || help.getSignatures().isEmpty() || !hasFocus()) {
                signature.hide();
                return;
            }
            area.getCaretBounds().ifPresent(b -> signature.showAbove(area, b, signatureText(help)));
        });
    }

    private static String signatureText(SignatureHelp h) {
        int active = h.getActiveSignature() == null ? 0 : Math.min(h.getActiveSignature(), h.getSignatures().size() - 1);
        StringBuilder s = new StringBuilder();
        int from = Math.max(0, Math.min(active - 1, h.getSignatures().size() - 3));
        for (int i = from; i < Math.min(h.getSignatures().size(), from + 3); i++) {
            if (!s.isEmpty()) s.append('\n');
            s.append(i == active ? "» " : "   ").append(h.getSignatures().get(i).getLabel());
        }
        return s.toString();
    }

    /** Grob: Steht links in dieser Anweisung noch eine offene Klammer? */
    private boolean insideCall() {
        String before = area.getText(area.getCurrentParagraph(), 0, area.getCurrentParagraph(), area.getCaretColumn());
        int depth = 0;
        for (char c : before.toCharArray()) depth += c == '(' ? 1 : c == ')' ? -1 : 0;
        return depth > 0;
    }

    // ---------------------------------------------------------------- Navigation

    void definition(int offset) {
        if (!ready("Go to definition")) return;
        then(session.definition(file, position(offset)), list -> {
            if (list.isEmpty()) app.workspace().toast("No definition found.", Tone.INFO);
            else if (list.size() == 1) open(list.get(0));
            else choose("Definitions", list);
        });
    }

    void references() {
        if (!ready("Find usages")) return;
        then(session.references(file, position(area.getCaretPosition())), list -> {
            if (list.isEmpty()) app.workspace().toast("No usages found.", Tone.INFO);
            else choose(list.size() + (list.size() == 1 ? " usage" : " usages"), list);
        });
    }

    private void open(Location l) {
        LspSession s = session;
        LspService.toPath(l.getUri()).ifPresentOrElse(p -> app.workspace().openFile(p, l.getRange().getStart().getLine() + 1),
                () -> app.workspace().openTab(new SourceTab(app, l.getUri(), s.classFile(l.getUri()),
                        l.getRange().getStart().getLine() + 1)));
    }

    private void choose(String title, List<Location> locations) {
        // Die Zeilen selbst zeigen, sonst sagt die Liste wenig; dafuer werden die Dateien im Hintergrund gelesen.
        Async.run(() -> {
            List<PaletteItem> items = new ArrayList<>();
            for (Location l : locations.subList(0, Math.min(300, locations.size()))) {
                Path p = LspService.toPath(l.getUri()).orElse(null);
                int line = l.getRange().getStart().getLine();
                String name = p == null ? SourceTab.name(l.getUri()) : Texts.name(p);
                items.add(new PaletteItem(name + ":" + (line + 1), p == null ? "" : line(p, line), "fth-corner-down-right", "", () -> open(l)));
            }
            return items;
        }, items -> app.workspace().choose(title, items));
    }

    private static String line(Path p, int line) {
        try {
            String[] lines = TextFile.load(p).text().split("\n", -1);
            return line < lines.length ? lines[line].strip() : "";
        } catch (java.io.IOException e) {
            return "";
        }
    }

    void symbols() {
        if (!ready("The outline")) return;
        then(session.symbols(file), list -> {
            List<PaletteItem> items = new ArrayList<>();
            for (Either<SymbolInformation, DocumentSymbol> e : list) {
                if (e.isRight()) collect(e.getRight(), "", items);
                else items.add(symbol(e.getLeft().getName(), "", e.getLeft().getLocation().getRange()));
            }
            app.workspace().choose("Go to symbol", items);
        });
    }

    private void collect(DocumentSymbol s, String parent, List<PaletteItem> items) {
        items.add(symbol(s.getName(), parent, s.getSelectionRange()));
        if (s.getChildren() != null) s.getChildren().forEach(c -> collect(c, s.getName(), items));
    }

    private PaletteItem symbol(String name, String parent, Range r) {
        return new PaletteItem(name, parent, "fth-hash", "", () -> tab.goToLine(r.getStart().getLine() + 1));
    }

    void nextProblem(int direction) {
        if (markers.isEmpty()) {
            app.workspace().toast("No problems in this file.", Tone.SUCCESS);
            return;
        }
        List<Marker> sorted = markers.stream().sorted(Comparator.comparingInt(m -> m.start)).toList();
        int caret = area.getCaretPosition();
        Marker next = direction > 0
                ? sorted.stream().filter(m -> m.start > caret).findFirst().orElse(sorted.get(0))
                : sorted.stream().filter(m -> m.start < caret).reduce((a, b) -> b).orElse(sorted.get(sorted.size() - 1));
        area.moveTo(next.start);
        area.requestFollowCaret();
        Platform.runLater(() -> area.getCaretBounds().ifPresent(b ->
                info.show(area, new Point2D(b.getMinX(), b.getMaxY()), List.of(message(next.diagnostic)), "", this::actions)));
    }

    // ---------------------------------------------------------------- Aendern

    void rename() {
        if (!ready("Rename")) return;
        String text = area.getText();
        int caret = area.getCaretPosition();
        int a = caret;
        int b = caret;
        while (a > 0 && CompletionPopup.isWordPart(text.charAt(a - 1))) a--;
        while (b < text.length() && CompletionPopup.isWordPart(text.charAt(b))) b++;
        if (a == b) {
            app.workspace().toast("Put the cursor on the name you want to change.", Tone.INFO);
            return;
        }
        String old = text.substring(a, b);
        Position at = position(a);
        TextField field = new TextField(old);
        field.setPrefColumnCount(Math.max(16, old.length() + 6));
        field.getStyleClass().add("rename-field");
        Popup popup = new Popup();
        popup.setAutoHide(true);
        popup.getContent().add(field);
        field.setOnKeyPressed(e -> {
            if (e.getCode() != KeyCode.ENTER) return;
            popup.hide();
            rename(at, old, field.getText().trim());
        });
        area.getCaretBounds().ifPresent(c -> {
            popup.show(area, c.getMinX() - 10, c.getMaxY() + 2);
            field.requestFocus();
            field.selectAll();
        });
    }

    /** Benennt den Typ um, der in dieser Datei deklariert ist. @return false, wenn der Server nicht bereit oder kein solcher Typ da ist */
    boolean renameType(String old, String name, Runnable done) {
        if (session == null || session.state() != LspSession.State.READY) return false;
        Matcher m = Pattern.compile("\\b(?:class|interface|enum|record)\\s+(" + Pattern.quote(old) + ")\\b").matcher(area.getText());
        if (!m.find()) return false;
        rename(position(m.start(1)), old, name, done);
        return true;
    }

    private void rename(Position at, String old, String name) {
        rename(at, old, name, () -> { });
    }

    private void rename(Position at, String old, String name, Runnable done) {
        if (name.isEmpty() || name.equals(old)) return;
        String before = area.getText();
        thenOrTell(session.rename(file, at, name), edit -> {
            if (!area.getText().equals(before)) { // die Stellen des Servers passen nicht mehr zum Text
                app.workspace().toast("You kept typing, so nothing was renamed. Please try again.", Tone.INFO);
                return;
            }
            if (edit == null) {
                app.workspace().toast("“" + old + "” can't be renamed here.", Tone.INFO);
                return;
            }
            WorkspaceEdits.Result r = new WorkspaceEdits(app).apply(edit);
            if (r.ok()) {
                app.workspace().toast(r.changes() + (r.changes() == 1 ? " place" : " places") + " in " + r.files()
                        + (r.files() == 1 ? " file" : " files") + " renamed.", Tone.SUCCESS);
            }
            flush();
            done.run();
        });
    }

    /** Menue mit Korrekturen und Umbauten fuer die Auswahl oder die Cursorposition. */
    void actions() {
        if (!ready("Code actions")) return;
        int from = area.getSelection().getStart();
        int to = area.getSelection().getEnd();
        Range range = new Range(position(from), position(to));
        List<Diagnostic> here = new ArrayList<>(at(from, to).stream().map(m -> m.diagnostic).toList());
        if (here.isEmpty() && from == to) { // sonst die der ganzen Zeile
            int start = area.getAbsolutePosition(area.getCurrentParagraph(), 0);
            List<Marker> line = at(start, start + area.getParagraphLength(area.getCurrentParagraph()));
            if (!line.isEmpty()) {
                here.addAll(line.stream().map(m -> m.diagnostic).toList());
                range = here.get(0).getRange();
            }
        }
        thenOrTell(session.codeActions(file, range, here, null), this::showActions);
    }

    private void showActions(List<Either<Command, CodeAction>> actions) {
        if (actions.isEmpty()) {
            app.workspace().toast("No actions here.", Tone.INFO);
            return;
        }
        ContextMenu menu = new ContextMenu();
        int group = -1;
        for (Either<Command, CodeAction> a : actions.stream().sorted(Comparator.comparingInt(EditorIntelligence::rank)).limit(22).toList()) {
            if (group >= 0 && rank(a) != group) menu.getItems().add(new SeparatorMenuItem());
            group = rank(a);
            MenuItem item = new MenuItem(a.isLeft() ? a.getLeft().getTitle() : a.getRight().getTitle());
            item.setMnemonicParsing(false);
            item.setOnAction(e -> thenOrTell(session.run(a), x -> flush()));
            menu.getItems().add(item);
        }
        Bounds b = area.getCaretBounds().orElse(null);
        if (b != null) menu.show(area, b.getMinX(), b.getMaxY() + 4);
        else menu.show(area, javafx.geometry.Side.TOP, 40, 40);
    }

    private static int rank(Either<Command, CodeAction> a) {
        String kind = a.isRight() && a.getRight().getKind() != null ? a.getRight().getKind() : "";
        return kind.startsWith(CodeActionKind.QuickFix) ? 0 : kind.startsWith(CodeActionKind.Refactor) ? 1
                : kind.startsWith(CodeActionKind.Source) ? 2 : 3;
    }

    void organizeImports() {
        if (!ready("Organize imports")) return;
        Range all = new Range(new Position(0, 0), position(area.getLength()));
        thenOrTell(session.codeActions(file, all, List.of(), List.of(CodeActionKind.SourceOrganizeImports)), list -> {
            if (list.isEmpty()) app.workspace().toast("Imports are already organized.", Tone.INFO);
            else thenOrTell(session.run(list.get(0)), x -> flush());
        });
    }

    void format() {
        if (!ready("Format")) return;
        String before = area.getText();
        thenOrTell(session.format(file, app.prefs().editor.tabSize, app.prefs().editor.insertSpaces), edits -> {
            if (area.getText().equals(before)) tab.applyEdits(edits);
        });
    }

}
