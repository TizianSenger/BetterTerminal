package dev.gimbal.editor;

import dev.gimbal.core.PathUtil;
import dev.gimbal.core.TextFile;
import dev.gimbal.ext.AppContext;
import dev.gimbal.ext.Workspace.Tone;
import dev.gimbal.lsp.LspService;
import dev.gimbal.lsp.TextEdits;
import org.eclipse.lsp4j.CreateFile;
import org.eclipse.lsp4j.DeleteFile;
import org.eclipse.lsp4j.FileChangeType;
import org.eclipse.lsp4j.RenameFile;
import org.eclipse.lsp4j.ResourceOperation;
import org.eclipse.lsp4j.TextDocumentEdit;
import org.eclipse.lsp4j.TextEdit;
import org.eclipse.lsp4j.WorkspaceEdit;
import org.eclipse.lsp4j.jsonrpc.messages.Either;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Fuehrt Aenderungen ueber mehrere Dateien aus. Offene Dateien werden im Editor geaendert und bleiben bis
 * zum Speichern rueckgaengig machbar, alle anderen direkt auf der Platte.
 */
public final class WorkspaceEdits {
    public record Result(boolean ok, int files, int changes) {}

    private final AppContext app;
    private final Map<Path, FileChangeType> onDisk = new LinkedHashMap<>();
    private int files;
    private int changes;

    public WorkspaceEdits(AppContext app) {
        this.app = app;
    }

    public Result apply(WorkspaceEdit edit) {
        boolean ok = true;
        try {
            if (edit.getDocumentChanges() != null) {
                for (Either<TextDocumentEdit, ResourceOperation> c : edit.getDocumentChanges()) {
                    if (c.isRight()) {
                        resource(c.getRight());
                    } else {
                        List<TextEdit> edits = c.getLeft().getEdits().stream().filter(Either::isLeft).map(Either::getLeft).toList();
                        text(path(c.getLeft().getTextDocument().getUri()), edits);
                    }
                }
            } else if (edit.getChanges() != null) {
                for (Map.Entry<String, List<TextEdit>> e : edit.getChanges().entrySet()) text(path(e.getKey()), e.getValue());
            }
        } catch (IOException e) {
            ok = false;
            app.workspace().toast("Change only partly applied: " + e.getMessage(), Tone.ERROR);
        }
        app.lsp.filesChanged(onDisk); // sofort, statt auf die Dateiueberwachung zu warten
        if (!onDisk.isEmpty()) app.git.refresh();
        return new Result(ok, files, changes);
    }

    private static Path path(String uri) throws IOException {
        return LspService.toPath(uri).orElseThrow(() -> new IOException("Libraries can't be changed"));
    }

    private Optional<EditorTab> editor(Path file) {
        return app.workspace().tabs().stream().filter(EditorTab.class::isInstance).map(EditorTab.class::cast)
                .filter(t -> t.file().equals(file)).findFirst();
    }

    private void text(Path file, List<TextEdit> edits) throws IOException {
        if (edits.isEmpty()) return;
        files++;
        changes += edits.size();
        Optional<EditorTab> open = editor(file);
        if (open.isPresent() && open.get().loaded()) {
            open.get().applyEdits(edits);
            return;
        }
        TextFile t = TextFile.load(file);
        t.save(file, TextEdits.apply(t.text(), edits));
        onDisk.putIfAbsent(file, FileChangeType.Changed);
    }

    private void resource(ResourceOperation op) throws IOException {
        if (op instanceof CreateFile c) {
            Path p = path(c.getUri());
            if (!Files.exists(p)) {
                PathUtil.createParents(p);
                Files.createFile(p);
                onDisk.put(p, FileChangeType.Created);
            }
        } else if (op instanceof RenameFile r) {
            Path from = path(r.getOldUri());
            Path to = path(r.getNewUri());
            if (Files.exists(to) && !Files.isSameFile(from, to)) throw new FileAlreadyExistsException(to.toString());
            // Der Editor haengt an seinem Pfad: speichern, schliessen und unter dem neuen Namen wieder oeffnen.
            Optional<EditorTab> open = editor(from);
            if (open.isPresent() && !open.get().saveForMove()) throw new IOException(from.getFileName() + " could not be saved");
            PathUtil.rename(from, to);
            onDisk.put(from, FileChangeType.Deleted);
            onDisk.put(to, FileChangeType.Created);
            if (open.isPresent()) {
                app.workspace().closeTab(open.get());
                app.workspace().openFile(to);
            }
        } else if (op instanceof DeleteFile d) {
            // Kommt bei den angebotenen Aktionen nicht vor; im Zweifel nichts loeschen.
            throw new IOException("Deleting " + path(d.getUri()).getFileName() + " was not carried out");
        }
    }
}
