package dev.gimbal.lsp;

import org.eclipse.lsp4j.TextDocumentIdentifier;
import org.eclipse.lsp4j.jsonrpc.services.JsonRequest;
import org.eclipse.lsp4j.services.LanguageServer;

import java.util.concurrent.CompletableFuture;

/** LSP plus zwei Erweiterungen von JDT: Bibliotheksklassen ansehen und das Projekt uebersetzen. */
public interface GimbalServer extends LanguageServer {
    @JsonRequest("java/classFileContents")
    CompletableFuture<String> classFileContents(TextDocumentIdentifier document);

    /** @param full alles neu statt nur Geaendertes @return 0 fehlgeschlagen, 1 gut, 2 mit Fehlern, 3 abgebrochen */
    @JsonRequest("java/buildWorkspace")
    CompletableFuture<Object> buildWorkspace(boolean full);
}
