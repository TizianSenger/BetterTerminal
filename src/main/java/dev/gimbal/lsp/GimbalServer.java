package dev.gimbal.lsp;

import org.eclipse.lsp4j.TextDocumentIdentifier;
import org.eclipse.lsp4j.jsonrpc.services.JsonRequest;
import org.eclipse.lsp4j.services.LanguageServer;

import java.util.concurrent.CompletableFuture;

/** LSP plus die eine JDT-Erweiterung, mit der sich Bibliotheksklassen ansehen lassen. */
public interface GimbalServer extends LanguageServer {
    @JsonRequest("java/classFileContents")
    CompletableFuture<String> classFileContents(TextDocumentIdentifier document);
}
