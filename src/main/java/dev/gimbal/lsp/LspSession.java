package dev.gimbal.lsp;

import javafx.application.Platform;
import dev.gimbal.core.Activity;
import dev.gimbal.core.PathUtil;
import dev.gimbal.terminal.SearchPath;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.eclipse.lsp4j.*;
import org.eclipse.lsp4j.jsonrpc.Launcher;
import org.eclipse.lsp4j.jsonrpc.messages.Either;
import org.eclipse.lsp4j.jsonrpc.services.JsonNotification;
import org.eclipse.lsp4j.launch.LSPLauncher;
import org.eclipse.lsp4j.services.LanguageClient;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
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
    private final Map<Path, Integer> versions = new ConcurrentHashMap<>(); // auch der Abfrage-Thread liest
    private final List<Runnable> beforeInit = new ArrayList<>();
    private final ReentrantLock lock = new ReentrantLock();
    private Process process;
    private ProjectWatcher watcher;
    private GimbalServer server;
    private boolean initialized;
    private volatile ServerCapabilities capabilities = new ServerCapabilities();
    private volatile State state = State.STARTING;
    private volatile String message = "starting …";
    private volatile Activity.Task starting;
    private static final long IDLE_MINUTES = 10;
    private volatile long idleSince = System.nanoTime();

    LspSession(ServerSpec spec, Path root, LspService service) {
        this.spec = spec;
        this.root = root;
        this.service = service;
    }

    /** Startet den Server; laeuft im Hintergrund. Wurde die Sitzung inzwischen beendet, startet nichts mehr. */
    void start(List<String> command, Path log) {
        if (state == State.FAILED) return;
        try {
            PathUtil.createParents(log);
            ProcessBuilder pb = new ProcessBuilder(command).directory(root.toFile()).redirectError(log.toFile());
            SearchPath.update(pb.environment());
            process = pb.start();
        } catch (IOException e) {
            fail("could not start: " + e.getMessage());
            return;
        }
        if (state == State.FAILED) { // waehrend des Startens beendet
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
            return;
        }
        Launcher<GimbalServer> launcher = new LSPLauncher.Builder<GimbalServer>()
                .setLocalService(this).setRemoteInterface(GimbalServer.class)
                .setInput(process.getInputStream()).setOutput(process.getOutputStream())
                .setExecutorService(Executors.newCachedThreadPool(Thread.ofPlatform().daemon().name("gimbal-lsp-", 0).factory()))
                .create();
        server = launcher.getRemoteProxy();
        launcher.startListening();
        process.onExit().thenAccept(p -> {
            // Nicht von Gimbal beendet: abgestuerzt. Der Dienst startet ihn neu.
            if (state == State.FAILED) return;
            fail("stopped unexpectedly (code " + p.exitValue() + ")");
            service.crashed(this);
        });
        server.initialize(initializeParams()).whenComplete((result, error) -> {
            if (state == State.FAILED) return; // inzwischen beendet, sonst bliebe die Dateiueberwachung uebrig
            if (error != null) {
                fail("initialization failed");
                return;
            }
            capabilities = result.getCapabilities();
            watcher = ProjectWatcher.start(root, this::filesChanged);
            server.initialized(new InitializedParams());
            Map<String, Object> settings = spec.settings().apply(root);
            if (!settings.isEmpty()) server.getWorkspaceService().didChangeConfiguration(new DidChangeConfigurationParams(settings));
            lock.lock();
            try {
                initialized = true;
                beforeInit.forEach(Runnable::run);
                beforeInit.clear();
            } finally {
                lock.unlock();
            }
            // JDT meldet selbst, wann das Projekt eingelesen ist.
            if (!JavaServer.ID.equals(spec.id())) update(State.READY, "ready");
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
        text.setDiagnostic(new DiagnosticCapabilities(false));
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
        p.setClientInfo(new ClientInfo("Gimbal"));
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
        Activity.Task t = starting;
        if (t != null && s != State.STARTING) {
            starting = null;
            if (s == State.READY) t.done("Started " + spec.name() + " language server");
            else t.failed(spec.name() + " language server " + text);
        }
        service.stateChanged();
    }

    /** Meldet, wenn der Start fertig ist oder scheitert. */
    void onReadyOrFailed(Activity.Task task) {
        starting = task;
        if (state != State.STARTING) update(state, message);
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
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException | RuntimeException e) {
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
    private void send(Runnable r) {
        lock.lock();
        try {
            if (state == State.FAILED) return;
            if (initialized) r.run();
            else beforeInit.add(r);
        } finally {
            lock.unlock();
        }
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
        pullSoon(file);
    }

    public void change(Path file, String text) {
        send(() -> server.getTextDocumentService().didChange(new DidChangeTextDocumentParams(
                new VersionedTextDocumentIdentifier(file.toUri().toString(), versions.merge(file, 1, Integer::sum)),
                List.of(new TextDocumentContentChangeEvent(text)))));
        pull(file);
    }

    public void saved(Path file) {
        send(() -> server.getTextDocumentService().didSave(new DidSaveTextDocumentParams(id(file))));
        pull(file);
    }

    // ---------------------------------------------------------------- Abgefragte Fehler

    private boolean pulls() {
        return usable() && capabilities.getDiagnosticProvider() != null;
    }

    /**
     * Neuere Server (z. B. csharp-ls) schicken Fehler nicht von selbst, sie werden abgefragt.
     * Das Ergebnis landet am selben Ort wie gemeldete Fehler.
     */
    private void pull(Path file) {
        send(() -> {
            if (!pulls() || !versions.containsKey(file)) return;
            server.getTextDocumentService().diagnostic(new DocumentDiagnosticParams(id(file))).whenComplete((report, error) -> {
                if (error != null || report == null || !report.isRelatedFullDocumentDiagnosticReport()) return;
                service.diagnosticsReceived(file.toUri().toString(), report.getRelatedFullDocumentDiagnosticReport().getItems());
            });
        });
    }

    /** Nach dem Oeffnen laedt der Server oft noch das Projekt. Ein paar Mal nachfragen, bis die Antwort stimmt. */
    private void pullSoon(Path file) {
        for (int seconds : new int[]{1, 3, 6, 12, 25, 45}) PULLS.schedule(() -> pull(file), seconds, TimeUnit.SECONDS);
    }

    private static final ScheduledExecutorService PULLS =
            Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("gimbal-diagnostics").factory());

    @Override
    public CompletableFuture<Void> refreshDiagnostics() {
        List.copyOf(versions.keySet()).forEach(this::pull);
        return CompletableFuture.completedFuture(null);
    }

    public void close(Path file) {
        send(() -> {
            versions.remove(file);
            server.getTextDocumentService().didClose(new DidCloseTextDocumentParams(id(file)));
        });
        if (!versions.isEmpty()) return;
        idleSince = System.nanoTime();
        PULLS.schedule(() -> Platform.runLater(() -> service.stopIfIdle(this)), IDLE_MINUTES * 60 + 5, TimeUnit.SECONDS);
    }

    boolean idle() {
        return versions.isEmpty() && System.nanoTime() - idleSince >= IDLE_MINUTES * 60_000_000_000L;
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
        return "java.apply.workspaceEdit".equals(c.getCommand());
    }

    // ---------------------------------------------------------------- Nur Java

    /** Uebersetzt Geaendertes. False, wenn dabei Fehler blieben. */
    public CompletableFuture<Boolean> build() {
        return server.buildWorkspace(false).thenApply(r -> {
            String status = String.valueOf(r).replaceFirst("\\.0$", "");
            return "1".equals(status) || "SUCCEED".equals(status);
        });
    }

    /** Klassenpfad des Projekts, zu dem die Datei gehoert. @param test auch, was nur Tests brauchen */
    public CompletableFuture<List<String>> classpath(Path file, boolean test) {
        ExecuteCommandParams ask = new ExecuteCommandParams("java.project.getClasspaths",
                List.of(file.toUri().toString(), "{\"scope\":\"" + (test ? "test" : "runtime") + "\"}"));
        return server.getWorkspaceService().executeCommand(ask).thenApply(r -> {
            List<String> paths = new ArrayList<>();
            // Je nach Version kommt ein JSON-Baum oder eine Map an
            if (!(new com.google.gson.Gson().toJsonTree(r) instanceof JsonObject o)) return paths;
            for (String key : new String[]{"classpaths", "modulepaths"}) {
                if (o.has(key)) o.getAsJsonArray(key).forEach(p -> paths.add(p.getAsString()));
            }
            return paths;
        });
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
        // Fuer ganze Abschnitte lieber ein leeres Objekt als null: csharp-ls stuerzt sonst ab.
        return value == null && !section.contains(".") ? Map.of() : value;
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
        if ("ServiceReady".equals(type)) update(State.READY, "ready");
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
