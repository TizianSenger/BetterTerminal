package dev.gimbal.lsp;

import org.eclipse.lsp4j.*;
import org.eclipse.lsp4j.jsonrpc.messages.Either;
import org.eclipse.lsp4j.launch.LSPLauncher;
import org.eclipse.lsp4j.services.LanguageClient;
import org.eclipse.lsp4j.services.LanguageClientAware;
import org.eclipse.lsp4j.services.LanguageServer;
import org.eclipse.lsp4j.services.TextDocumentService;
import org.eclipse.lsp4j.services.WorkspaceService;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ein Sprachserver fuer Tests: Er beantwortet jede Anfrage, die Gimbal stellt, mit festen, vorhersagbaren Antworten.
 * So laesst sich jede Funktion der Code-Intelligenz pruefen, ohne einen echten Server und ohne dessen Launen.
 *
 * <p>Regeln: Eine Zeile mit "fehler" ist ein Fehler, eine mit "warnung" eine Warnung. Das Wort unter dem Cursor heisst
 * fuer Umbenennen und Fundstellen alle gleichen Woerter der Datei.
 */
public final class FakeServer implements LanguageServer, LanguageClientAware, TextDocumentService, WorkspaceService {
    private final Map<String, String> texts = new ConcurrentHashMap<>();
    private LanguageClient client;
    private static final String LIBRARY = "jdt://contents/fake.jar/fake/Tabelle.class?x=1";

    public static void main(String[] args) throws Exception {
        FakeServer server = new FakeServer();
        var launcher = LSPLauncher.createServerLauncher(server, System.in, System.out);
        server.connect(launcher.getRemoteProxy());
        launcher.startListening().get();
    }

    @Override
    public void connect(LanguageClient c) {
        client = c;
    }

    @Override
    public CompletableFuture<InitializeResult> initialize(InitializeParams params) {
        ServerCapabilities c = new ServerCapabilities();
        c.setTextDocumentSync(TextDocumentSyncKind.Full);
        CompletionOptions completion = new CompletionOptions(true, List.of("."));
        c.setCompletionProvider(completion);
        c.setHoverProvider(true);
        c.setSignatureHelpProvider(new SignatureHelpOptions(List.of("(", ",")));
        c.setDefinitionProvider(true);
        c.setReferencesProvider(true);
        c.setRenameProvider(true);
        c.setCodeActionProvider(true);
        c.setDocumentFormattingProvider(true);
        c.setDocumentSymbolProvider(true);
        c.setExecuteCommandProvider(new ExecuteCommandOptions(List.of("fake.fix")));
        return CompletableFuture.completedFuture(new InitializeResult(c, new ServerInfo("Fake", "1")));
    }

    /** Nach dem Start: alles, was ein Server von sich aus schickt, einmal. */
    @Override
    public void initialized(InitializedParams params) {
        client.showMessage(new MessageParams(MessageType.Error, "Probe einer Fehlermeldung"));
        client.showMessage(new MessageParams(MessageType.Info, "nur zur Info"));
        client.logMessage(new MessageParams(MessageType.Log, "Protokoll"));
        client.telemetryEvent(Map.of("a", 1));
        client.showMessageRequest(new ShowMessageRequestParams(List.of(new MessageActionItem("Ok"))));
        client.workspaceFolders();
    }

    @Override
    public CompletableFuture<Object> shutdown() {
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public void exit() {
        System.exit(0);
    }

    @Override
    public TextDocumentService getTextDocumentService() {
        return this;
    }

    @Override
    public WorkspaceService getWorkspaceService() {
        return this;
    }

    // ---------------------------------------------------------------- Dokumente

    @Override
    public void didOpen(DidOpenTextDocumentParams p) {
        texts.put(p.getTextDocument().getUri(), p.getTextDocument().getText());
        publish(p.getTextDocument().getUri());
    }

    @Override
    public void didChange(DidChangeTextDocumentParams p) {
        texts.put(p.getTextDocument().getUri(), p.getContentChanges().get(p.getContentChanges().size() - 1).getText());
        publish(p.getTextDocument().getUri());
    }

    @Override
    public void didClose(DidCloseTextDocumentParams p) {
        texts.remove(p.getTextDocument().getUri());
    }

    @Override
    public void didSave(DidSaveTextDocumentParams p) {
        publish(p.getTextDocument().getUri());
    }

    private void publish(String uri) {
        List<Diagnostic> found = new ArrayList<>();
        String[] lines = texts.getOrDefault(uri, "").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            int at = lines[i].indexOf("fehler");
            if (at >= 0) found.add(diagnostic(i, at, "fehler", DiagnosticSeverity.Error, "Hier ist ein Fehler"));
            at = lines[i].indexOf("warnung");
            if (at >= 0) found.add(diagnostic(i, at, "warnung", DiagnosticSeverity.Warning, "Das ist nur eine Warnung"));
        }
        client.publishDiagnostics(new PublishDiagnosticsParams(uri, found));
    }

    private static Diagnostic diagnostic(int line, int at, String word, DiagnosticSeverity severity, String message) {
        Diagnostic d = new Diagnostic(new Range(new Position(line, at), new Position(line, at + word.length())), message, severity, "fake");
        d.setCode("F" + line);
        return d;
    }

    private String word(TextDocumentIdentifier doc, Position p) {
        String[] lines = texts.getOrDefault(doc.getUri(), "").split("\n", -1);
        if (p.getLine() >= lines.length) return "";
        String line = lines[p.getLine()];
        int a = Math.min(p.getCharacter(), line.length());
        int b = a;
        while (a > 0 && Character.isLetterOrDigit(line.charAt(a - 1))) a--;
        while (b < line.length() && Character.isLetterOrDigit(line.charAt(b))) b++;
        return line.substring(a, b);
    }

    private List<Range> occurrences(String uri, String word) {
        List<Range> out = new ArrayList<>();
        if (word.isEmpty()) return out;
        String[] lines = texts.getOrDefault(uri, "").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            for (int at = lines[i].indexOf(word); at >= 0; at = lines[i].indexOf(word, at + 1)) {
                out.add(new Range(new Position(i, at), new Position(i, at + word.length())));
            }
        }
        return out;
    }

    /** Wie jdt.ls: der Quelltext einer Klasse aus einer Bibliothek. */
    @org.eclipse.lsp4j.jsonrpc.services.JsonRequest("java/classFileContents")
    public CompletableFuture<String> classFileContents(TextDocumentIdentifier document) {
        return CompletableFuture.completedFuture(LIBRARY.equals(document.getUri()) ? "class Tabelle {\r\n  int spalten;\r\n  int zeilen;\r\n}\r\n" : null);
    }

    // ---------------------------------------------------------------- Antworten

    @Override
    public CompletableFuture<Either<List<CompletionItem>, CompletionList>> completion(CompletionParams p) {
        CompletionItem plain = new CompletionItem("laenge");
        plain.setKind(CompletionItemKind.Method);
        plain.setDetail("laenge() : int - Text");
        // Ein Import oben in der Datei, wie ein Java-Server ihn mitschickt
        plain.setAdditionalTextEdits(List.of(new TextEdit(new Range(new Position(0, 0), new Position(0, 0)), "-- import laenge\n")));
        CompletionItem snippet = new CompletionItem("schleife");
        snippet.setKind(CompletionItemKind.Snippet);
        snippet.setInsertTextFormat(InsertTextFormat.Snippet);
        snippet.setInsertText("schleife(${1:zahl}, ${2:mal})$0");
        CompletionItem field = new CompletionItem("feld");
        field.setKind(CompletionItemKind.Field);
        for (CompletionItemKind k : List.of(CompletionItemKind.Class, CompletionItemKind.Keyword, CompletionItemKind.Module, CompletionItemKind.Variable)) {
            CompletionItem more = new CompletionItem(k.name().toLowerCase());
            more.setKind(k);
            field.setSortText("z");
            snippet.setSortText("b");
            plain.setSortText("a");
            more.setSortText("y");
        }
        return CompletableFuture.completedFuture(Either.forRight(new CompletionList(false, List.of(plain, snippet, field))));
    }

    @Override
    public CompletableFuture<CompletionItem> resolveCompletionItem(CompletionItem item) {
        item.setDocumentation(new MarkupContent(MarkupKind.MARKDOWN, "Gibt die **Laenge** zurueck."));
        return CompletableFuture.completedFuture(item);
    }

    @Override
    public CompletableFuture<Hover> hover(HoverParams p) {
        String w = word(p.getTextDocument(), p.getPosition());
        if (w.isEmpty()) return CompletableFuture.completedFuture(null);
        return CompletableFuture.completedFuture(new Hover(new MarkupContent(MarkupKind.MARKDOWN,
                "```sql\n" + w + " : Zahl\n```\n\nDas ist **" + w + "**, siehe [Hilfe](https://example.invalid).")));
    }

    @Override
    public CompletableFuture<SignatureHelp> signatureHelp(SignatureHelpParams p) {
        SignatureInformation s = new SignatureInformation("schleife(zahl: int, mal: int)", "Wiederholt etwas.",
                List.of(new ParameterInformation("zahl: int"), new ParameterInformation("mal: int")));
        return CompletableFuture.completedFuture(new SignatureHelp(List.of(s), 0, 1));
    }

    @Override
    public CompletableFuture<Either<List<? extends Location>, List<? extends LocationLink>>> definition(DefinitionParams p) {
        String uri = p.getTextDocument().getUri();
        // "select" antwortet wie neuere Server mit LocationLink
        if ("select".equals(word(p.getTextDocument(), p.getPosition()))) {
            Range first = occurrences(uri, "select").get(0);
            return CompletableFuture.completedFuture(Either.forRight(List.of(new LocationLink(uri, first, first))));
        }
        // "tabelle" steht in einer Bibliothek: ein Ort ausserhalb des Projekts, dessen Text der Server liefert
        if ("tabelle".equals(word(p.getTextDocument(), p.getPosition()))) {
            return CompletableFuture.completedFuture(Either.forLeft(List.of(new Location(LIBRARY, new Range(new Position(2, 0), new Position(2, 3))))));
        }
        List<Range> all = occurrences(uri, word(p.getTextDocument(), p.getPosition()));
        return CompletableFuture.completedFuture(Either.forLeft(all.isEmpty() ? List.of() : List.of(new Location(uri, all.get(0)))));
    }

    @Override
    public CompletableFuture<List<? extends Location>> references(ReferenceParams p) {
        String uri = p.getTextDocument().getUri();
        return CompletableFuture.completedFuture(occurrences(uri, word(p.getTextDocument(), p.getPosition())).stream().map(r -> new Location(uri, r)).toList());
    }

    @Override
    public CompletableFuture<WorkspaceEdit> rename(RenameParams p) {
        String uri = p.getTextDocument().getUri();
        List<TextEdit> edits = occurrences(uri, word(p.getTextDocument(), p.getPosition())).stream().map(r -> new TextEdit(r, p.getNewName())).toList();
        return CompletableFuture.completedFuture(new WorkspaceEdit(Map.of(uri, edits)));
    }

    @Override
    public CompletableFuture<List<Either<Command, CodeAction>>> codeAction(CodeActionParams p) {
        String uri = p.getTextDocument().getUri();
        String[] lines = texts.getOrDefault(uri, "").split("\n", -1);
        int line = p.getRange().getStart().getLine();
        if (line < lines.length && lines[line].contains("nichts")) return CompletableFuture.completedFuture(List.of()); // hier gibt es keine
        CodeAction fix = new CodeAction("Fehler zu Ok machen");
        fix.setKind(CodeActionKind.QuickFix);
        List<TextEdit> edits = occurrences(uri, "fehler").stream().map(r -> new TextEdit(r, "ok")).toList();
        fix.setEdit(new WorkspaceEdit(Map.of(uri, edits)));
        fix.setDiagnostics(p.getContext().getDiagnostics());
        CodeAction organize = new CodeAction("Importe ordnen");
        organize.setKind(CodeActionKind.SourceOrganizeImports);
        organize.setEdit(new WorkspaceEdit(Map.of(uri, List.of())));
        Command command = new Command("Per Befehl reparieren", "fake.fix", List.of(uri));
        // Wie jdt.ls: ein Befehl, der die Aenderung gleich mitbringt; den fuehrt der Client selbst aus
        WorkspaceEdit direct = new WorkspaceEdit(Map.of(uri, occurrences(uri, "nichts").stream().map(r -> new TextEdit(r, "etwas")).toList()));
        Command apply = new Command("Direkt anwenden", "java.apply.workspaceEdit", List.of(direct));
        return CompletableFuture.completedFuture(List.of(Either.forRight(fix), Either.forRight(organize), Either.forLeft(command), Either.forLeft(apply)));
    }

    @Override
    public CompletableFuture<Object> executeCommand(ExecuteCommandParams p) {
        String uri = String.valueOf(p.getArguments().get(0)).replace("\"", "");
        List<TextEdit> edits = occurrences(uri, "warnung").stream().map(r -> new TextEdit(r, "hinweis")).toList();
        return client.applyEdit(new ApplyWorkspaceEditParams(new WorkspaceEdit(Map.of(uri, edits)))).thenApply(r -> null);
    }

    @Override
    public CompletableFuture<List<? extends TextEdit>> formatting(DocumentFormattingParams p) {
        String text = texts.getOrDefault(p.getTextDocument().getUri(), "");
        String[] lines = text.split("\n", -1);
        List<TextEdit> edits = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            String trimmed = lines[i].stripTrailing();
            if (!trimmed.equals(lines[i])) edits.add(new TextEdit(new Range(new Position(i, trimmed.length()), new Position(i, lines[i].length())), ""));
        }
        return CompletableFuture.completedFuture(edits);
    }

    @Override
    public CompletableFuture<List<Either<SymbolInformation, DocumentSymbol>>> documentSymbol(DocumentSymbolParams p) {
        List<Either<SymbolInformation, DocumentSymbol>> out = new ArrayList<>();
        String[] lines = texts.getOrDefault(p.getTextDocument().getUri(), "").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].startsWith("select")) continue;
            Range r = new Range(new Position(i, 0), new Position(i, lines[i].length()));
            DocumentSymbol s = new DocumentSymbol("abfrage " + i, SymbolKind.Function, r, r);
            s.setChildren(List.of(new DocumentSymbol("teil", SymbolKind.Variable, r, r)));
            out.add(Either.forRight(s));
        }
        return CompletableFuture.completedFuture(out);
    }

    // ---------------------------------------------------------------- Arbeitsbereich

    @Override
    public void didChangeConfiguration(DidChangeConfigurationParams p) {
    }

    @Override
    public void didChangeWatchedFiles(DidChangeWatchedFilesParams p) {
    }
}
