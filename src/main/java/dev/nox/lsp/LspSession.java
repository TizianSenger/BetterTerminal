package dev.nox.lsp;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.eclipse.lsp4j.*;
import org.eclipse.lsp4j.jsonrpc.Launcher;
import org.eclipse.lsp4j.jsonrpc.messages.Either;
import org.eclipse.lsp4j.jsonrpc.services.JsonNotification;
import org.eclipse.lsp4j.launch.LSPLauncher;
import org.eclipse.lsp4j.services.LanguageClient;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Ein laufender Sprachserver fuer einen Projektordner. Die Methoden kehren sofort zurueck;
 * Antworten kommen auf Hintergrund-Threads.
 */
public final class LspSession implements LanguageClient {
    private static final Logger LOG = Logger.getLogger(LspSession.class.getName());

    public enum State { STARTING, READY, FAILED }

    private final ServerSpec spec;
    private final Path root;
    private final LspService service;
    private final Map<Path, Integer> versions = new HashMap<>();
    private final List<Runnable> beforeInit = new ArrayList<>();
    private Process process;
    private ProjectWatcher watcher;
    private NoxServer server;
    private boolean initialized;
    private volatile ServerCapabilities capabilities = new ServerCapabilities();
    private volatile State state = State.STARTING;
    private volatile String message = "startet …";

    LspSession(ServerSpec spec, Path root, LspService service) {
        this.spec = spec;
        this.root = root;
        this.service = service;
    }

    void start(List<String> command, Path log) {
        try {
            Files.createDirectories(log.getParent());
            process = new ProcessBuilder(command).directory(root.toFile()).redirectError(log.toFile()).start();
        } catch (IOException e) {
            fail("konnte nicht starten: " + e.getMessage());
            return;
        }
        Launcher<NoxServer> launcher = new LSPLauncher.Builder<NoxServer>()
                .setLocalService(this).setRemoteInterface(NoxServer.class)
                .setInput(process.getInputStream()).setOutput(process.getOutputStream())
                .setExecutorService(Executors.newCachedThreadPool(Thread.ofPlatform().daemon().name("nox-lsp-", 0).factory()))
                .create();
        server = launcher.getRemoteProxy();
        launcher.startListening();
        process.onExit().thenAccept(p -> {
            if (state != State.FAILED) fail("wurde beendet (Code " + p.exitValue() + ")");
        });
        server.initialize(initializeParams()).whenComplete((result, error) -> {
            if (error != null) {
                fail("Anmeldung fehlgeschlagen");
                return;
            }
            capabilities = result.getCapabilities();
            watcher = ProjectWatcher.start(root, this::filesChanged);
            server.initialized(new InitializedParams());
            Map<String, Object> settings = spec.settings().apply(root);
            if (!settings.isEmpty()) server.getWorkspaceService().didChangeConfiguration(new DidChangeConfigurationParams(settings));
            synchronized (this) {
                initialized = true;
                beforeInit.forEach(Runnable::run);
                beforeInit.clear();
            }
            // JDT meldet selbst, wann das Projekt eingelesen ist.
            if (!spec.id().equals(JavaServer.ID)) update(State.READY, "bereit");
        });
    }

    private InitializeParams initializeParams() {
        TextDocumentClientCapabilities text = new TextDocumentClientCapabilities();
        CompletionItemCapabilities item = new CompletionItemCapabilities(true);
        item.setDocumentationFormat(List.of(MarkupKind.MARKDOWN, MarkupKind.PLAINTEXT));
        item.setResolveSupport(new CompletionItemResolveSupportCapabilities(List.of("documentation", "detail", "additionalTextEdits")));
        text.setCompletion(new CompletionCapabilities(item));
        text.setHover(new HoverCapabilities(List.of(MarkupKind.MARKDOWN, MarkupKind.PLAINTEXT), false));
        text.setSignatureHelp(new SignatureHelpCapabilities());
        text.setDefinition(new DefinitionCapabilities());
        text.setReferences(new ReferencesCapabilities());
        text.setFormatting(new FormattingCapabilities());
        DocumentSymbolCapabilities symbols = new DocumentSymbolCapabilities();
        symbols.setHierarchicalDocumentSymbolSupport(true);
        text.setDocumentSymbol(symbols);
        text.setRename(new RenameCapabilities(true, false));
        text.setPublishDiagnostics(new PublishDiagnosticsCapabilities(true));
        text.setSynchronization(new SynchronizationCapabilities(false, false, true));
        CodeActionCapabilities actions = new CodeActionCapabilities(new CodeActionLiteralSupportCapabilities(
                new CodeActionKindCapabilities(List.of(CodeActionKind.QuickFix, CodeActionKind.Refactor, CodeActionKind.RefactorExtract,
                        CodeActionKind.RefactorInline, CodeActionKind.RefactorRewrite, CodeActionKind.Source, CodeActionKind.SourceOrganizeImports))), false);
        actions.setDataSupport(true);
        actions.setResolveSupport(new CodeActionResolveSupportCapabilities(List.of("edit")));
        text.setCodeAction(actions);

        WorkspaceClientCapabilities workspace = new WorkspaceClientCapabilities();
        workspace.setApplyEdit(true);
        workspace.setConfiguration(true);
        workspace.setWorkspaceFolders(true);
        workspace.setDidChangeWatchedFiles(new DidChangeWatchedFilesCapabilities(true));
        workspace.setExecuteCommand(new ExecuteCommandCapabilities());
        WorkspaceEditCapabilities edit = new WorkspaceEditCapabilities();
        edit.setDocumentChanges(true);
        edit.setResourceOperations(List.of(ResourceOperationKind.Create, ResourceOperationKind.Rename, ResourceOperationKind.Delete));
        workspace.setWorkspaceEdit(edit);
        ClientCapabilities capabilities = new ClientCapabilities(workspace, text, null);
        capabilities.setWindow(new WindowClientCapabilities());
        capabilities.getWindow().setWorkDoneProgress(true);

        InitializeParams p = new InitializeParams();
        p.setProcessId((int) ProcessHandle.current().pid());
        p.setClientInfo(new ClientInfo("Nox"));
        p.setWorkspaceFolders(List.of(new WorkspaceFolder(root.toUri().toString(), String.valueOf(root.getFileName()))));
        p.setCapabilities(capabilities);
        p.setInitializationOptions(spec.options().apply(root));
        return p;
    }

    private void fail(String reason) {
        LOG.warning(spec.name() + " " + reason);
        update(State.FAILED, reason);
    }

    private void update(State s, String text) {
        state = s;
        message = text;
        service.stateChanged();
    }

    void stop() {
        state = State.FAILED;
        if (watcher != null) watcher.stop();
        if (process == null) return;
        Thread.ofPlatform().daemon().start(() -> {
            try {
                if (server != null && initialized) {
                    server.shutdown().get(2, TimeUnit.SECONDS);
                    server.exit();
                }
                if (process.waitFor(2, TimeUnit.SECONDS)) return;
            } catch (Exception e) {
                // dann eben ohne Abschied
            }
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
        });
    }

    /** Fuer Tests: Ist der Prozess wirklich weg? */
    boolean ended() {
        return process == null || !process.isAlive();
    }

    /** Nachrichten an den Server muessen nach der Anmeldung und in der richtigen Reihenfolge rausgehen. */
    private synchronized void send(Runnable r) {
        if (state == State.FAILED) return;
        if (initialized) r.run();
        else beforeInit.add(r);
    }

    private boolean usable() {
        return initialized && state != State.FAILED;
    }

    // ---------------------------------------------------------------- Dokumente

    private static TextDocumentIdentifier id(Path file) {
        return new TextDocumentIdentifier(file.toUri().toString());
    }

    public void open(Path file, String languageId, String text) {
        send(() -> {
            versions.put(file, 1);
            server.getTextDocumentService().didOpen(new DidOpenTextDocumentParams(
                    new TextDocumentItem(file.toUri().toString(), languageId, 1, text)));
        });
    }

    public void change(Path file, String text) {
        send(() -> server.getTextDocumentService().didChange(new DidChangeTextDocumentParams(
                new VersionedTextDocumentIdentifier(file.toUri().toString(), versions.merge(file, 1, Integer::sum)),
                List.of(new TextDocumentContentChangeEvent(text)))));
    }

    public void saved(Path file) {
        send(() -> server.getTextDocumentService().didSave(new DidSaveTextDocumentParams(id(file))));
    }

    public void close(Path file) {
        send(() -> {
            versions.remove(file);
            server.getTextDocumentService().didClose(new DidCloseTextDocumentParams(id(file)));
        });
    }

    /** Dateien, die ausserhalb des Editors entstanden, geaendert oder verschwunden sind. */
    public void filesChanged(Map<Path, FileChangeType> changes) {
        if (changes.isEmpty()) return;
        List<FileEvent> events = changes.entrySet().stream()
                .map(e -> new FileEvent(e.getKey().toUri().toString(), e.getValue())).toList();
        send(() -> server.getWorkspaceService().didChangeWatchedFiles(new DidChangeWatchedFilesParams(events)));
    }

    // ---------------------------------------------------------------- Anfragen

    public CompletableFuture<CompletionList> complete(Path file, Position p, String trigger) {
        if (!usable() || capabilities.getCompletionProvider() == null) return CompletableFuture.completedFuture(new CompletionList());
        CompletionContext context = trigger == null ? new CompletionContext(CompletionTriggerKind.Invoked)
                : new CompletionContext(CompletionTriggerKind.TriggerCharacter, trigger);
        return server.getTextDocumentService().completion(new CompletionParams(id(file), p, context))
                .thenApply(e -> e == null ? new CompletionList() : e.isLeft() ? new CompletionList(e.getLeft()) : e.getRight());
    }

    public boolean isCompletionTrigger(char c) {
        CompletionOptions o = capabilities.getCompletionProvider();
        // Leerzeichen und Stern loesen bei JDT Vorschlaege aus, die beim normalen Tippen nur stoeren.
        return o != null && o.getTriggerCharacters() != null && c != ' ' && c != '*' && o.getTriggerCharacters().contains(String.valueOf(c));
    }

    /** Holt nach, was der Server in der Liste weglaesst, vor allem noetige Imports. */
    public CompletableFuture<CompletionItem> resolve(CompletionItem item) {
        CompletionOptions o = capabilities.getCompletionProvider();
        if (!usable() || o == null || !Boolean.TRUE.equals(o.getResolveProvider())) return CompletableFuture.completedFuture(item);
        return server.getTextDocumentService().resolveCompletionItem(item)
                .completeOnTimeout(item, 1500, TimeUnit.MILLISECONDS).exceptionally(t -> item);
    }

    public CompletableFuture<Hover> hover(Path file, Position p) {
        return usable() ? server.getTextDocumentService().hover(new HoverParams(id(file), p)) : CompletableFuture.completedFuture(null);
    }

    public CompletableFuture<SignatureHelp> signature(Path file, Position p) {
        return usable() && capabilities.getSignatureHelpProvider() != null
                ? server.getTextDocumentService().signatureHelp(new SignatureHelpParams(id(file), p))
                : CompletableFuture.completedFuture(null);
    }

    public CompletableFuture<List<Location>> definition(Path file, Position p) {
        if (!usable()) return CompletableFuture.completedFuture(List.of());
        return server.getTextDocumentService().definition(new DefinitionParams(id(file), p)).thenApply(e -> {
            if (e == null) return List.of();
            if (e.isLeft()) return List.copyOf(e.getLeft());
            return e.getRight().stream().map(l -> new Location(l.getTargetUri(), l.getTargetSelectionRange())).toList();
        });
    }

    public CompletableFuture<List<Location>> references(Path file, Position p) {
        if (!usable()) return CompletableFuture.completedFuture(List.of());
        return server.getTextDocumentService().references(new ReferenceParams(id(file), p, new ReferenceContext(true)))
                .thenApply(l -> l == null ? List.of() : List.copyOf(l));
    }

    public CompletableFuture<WorkspaceEdit> rename(Path file, Position p, String newName) {
        return usable() ? server.getTextDocumentService().rename(new RenameParams(id(file), p, newName))
                : CompletableFuture.completedFuture(null);
    }

    public CompletableFuture<List<Either<Command, CodeAction>>> codeActions(Path file, Range range, List<Diagnostic> diagnostics, List<String> only) {
        if (!usable()) return CompletableFuture.completedFuture(List.of());
        CodeActionContext context = new CodeActionContext(diagnostics);
        if (only != null) context.setOnly(only);
        return server.getTextDocumentService().codeAction(new CodeActionParams(id(file), range, context))
                .thenApply(l -> l == null ? List.of() : l.stream().filter(this::supported).toList());
    }

    /** Manche Aktionen brauchen Dialoge, die nur die VS-Code-Erweiterung kennt. Die werden nicht angeboten. */
    private boolean supported(Either<Command, CodeAction> a) {
        if (a.isRight() && a.getRight().getDisabled() != null) return false;
        Command c = a.isLeft() ? a.getLeft() : a.getRight().getCommand();
        if (c == null) return a.isRight();
        return isApplyEdit(c) || capabilities.getExecuteCommandProvider() != null
                && capabilities.getExecuteCommandProvider().getCommands().contains(c.getCommand());
    }

    private static boolean isApplyEdit(Command c) {
        return c.getCommand().equals("java.apply.workspaceEdit");
    }

    /** Fuehrt eine Code-Aktion aus. Die Aenderungen landen bei {@link LspService#applyEdit}. */
    public CompletableFuture<Void> run(Either<Command, CodeAction> action) {
        if (action.isLeft()) return run(action.getLeft());
        CodeAction a = action.getRight();
        CompletableFuture<CodeAction> resolved = a.getEdit() == null && a.getData() != null
                ? server.getTextDocumentService().resolveCodeAction(a) : CompletableFuture.completedFuture(a);
        return resolved.thenCompose(r -> {
            CompletableFuture<Boolean> edit = r.getEdit() == null ? CompletableFuture.completedFuture(true) : service.applyEdit(r.getEdit());
            return edit.thenCompose(ok -> r.getCommand() == null ? CompletableFuture.completedFuture(null) : run(r.getCommand()));
        });
    }

    private CompletableFuture<Void> run(Command c) {
        if (isApplyEdit(c)) {
            WorkspaceEdit edit = new org.eclipse.lsp4j.jsonrpc.json.MessageJsonHandler(Map.of()).getGson()
                    .fromJson((JsonElement) c.getArguments().get(0), WorkspaceEdit.class);
            return service.applyEdit(edit).thenApply(ok -> null);
        }
        return server.getWorkspaceService().executeCommand(new ExecuteCommandParams(c.getCommand(), c.getArguments())).thenApply(x -> null);
    }

    public CompletableFuture<List<? extends TextEdit>> format(Path file, int tabSize, boolean spaces) {
        return usable() ? server.getTextDocumentService()
                .formatting(new DocumentFormattingParams(id(file), new FormattingOptions(tabSize, spaces)))
                .thenApply(l -> l == null ? List.of() : l)
                : CompletableFuture.completedFuture(List.of());
    }

    public CompletableFuture<List<Either<SymbolInformation, DocumentSymbol>>> symbols(Path file) {
        return usable() ? server.getTextDocumentService().documentSymbol(new DocumentSymbolParams(id(file)))
                .thenApply(l -> l == null ? List.of() : l)
                : CompletableFuture.completedFuture(List.of());
    }

    /** Quelltext einer Bibliotheksklasse zu einer {@code jdt://}-Adresse. */
    public CompletableFuture<String> classFile(String uri) {
        return server.classFileContents(new TextDocumentIdentifier(uri));
    }

    // ---------------------------------------------------------------- Nachrichten vom Server

    @Override
    public void publishDiagnostics(PublishDiagnosticsParams p) {
        service.diagnosticsReceived(p.getUri(), p.getDiagnostics());
    }

    @Override
    public CompletableFuture<ApplyWorkspaceEditResponse> applyEdit(ApplyWorkspaceEditParams p) {
        return service.applyEdit(p.getEdit()).thenApply(ApplyWorkspaceEditResponse::new);
    }

    @Override
    public CompletableFuture<List<Object>> configuration(ConfigurationParams p) {
        List<Object> answers = new ArrayList<>();
        for (ConfigurationItem i : p.getItems()) answers.add(setting(i.getSection()));
        return CompletableFuture.completedFuture(answers);
    }

    /** "python.analysis" sucht im Abschnitt python den Eintrag analysis; null = der Server nimmt seinen Standard. */
    private Object setting(String section) {
        Object value = spec.settings().apply(root);
        if (section == null || section.isEmpty()) return value;
        for (String part : section.split("\\.")) value = value instanceof Map<?, ?> m ? m.get(part) : null;
        return value;
    }

    @Override
    public CompletableFuture<List<WorkspaceFolder>> workspaceFolders() {
        return CompletableFuture.completedFuture(List.of(new WorkspaceFolder(root.toUri().toString(), String.valueOf(root.getFileName()))));
    }

    @Override
    public CompletableFuture<Void> registerCapability(RegistrationParams p) {
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<Void> unregisterCapability(UnregistrationParams p) {
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<Void> createProgress(WorkDoneProgressCreateParams p) {
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public void notifyProgress(ProgressParams p) {
        if (state == State.READY || p.getValue() == null || !p.getValue().isLeft()) return;
        WorkDoneProgressNotification n = p.getValue().getLeft();
        if (n instanceof WorkDoneProgressBegin b) update(state, b.getTitle());
        else if (n instanceof WorkDoneProgressReport r && r.getMessage() != null) update(state, r.getMessage());
    }

    /** JDT-eigene Meldung ueber den Projektimport. */
    @JsonNotification("language/status")
    public void status(JsonObject s) {
        String type = s.has("type") ? s.get("type").getAsString() : "";
        String text = s.has("message") && !s.get("message").isJsonNull() ? s.get("message").getAsString() : "";
        if (type.equals("ServiceReady")) update(State.READY, "bereit");
        else if (state != State.READY && !text.isBlank()) update(state, text);
    }

    @JsonNotification("language/eventNotification")
    public void event(JsonObject e) {
        // z. B. geaenderter Classpath; die neuen Diagnosen kommen von allein
    }

    @JsonNotification("language/actionableNotification")
    public void actionable(JsonObject e) {
        // Vorschlaege der VS-Code-Erweiterung, hier ohne Bedeutung
    }

    @Override
    public void telemetryEvent(Object o) {}

    @Override
    public void showMessage(MessageParams p) {
        if (p.getType() == MessageType.Error) LOG.log(Level.INFO, "{0}: {1}", new Object[]{spec.name(), p.getMessage()});
    }

    @Override
    public CompletableFuture<MessageActionItem> showMessageRequest(ShowMessageRequestParams p) {
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public void logMessage(MessageParams p) {}

    public ServerSpec spec() { return spec; }
    public Path root() { return root; }
    public State state() { return state; }
    public String message() { return message; }
}
