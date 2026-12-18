package dev.gimbal.lsp;

import dev.gimbal.core.PathUtil;
import dev.gimbal.core.Texts;
import java.util.Locale;
import dev.gimbal.core.Settings;
import dev.gimbal.core.SettingsStore;
import dev.gimbal.git.GitService;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyLongProperty;
import javafx.beans.property.ReadOnlyLongWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableMap;
import org.eclipse.lsp4j.Diagnostic;
import org.eclipse.lsp4j.FileChangeType;
import org.eclipse.lsp4j.WorkspaceEdit;

import java.io.IOException;
import java.net.URI;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/** Startet Sprachserver bei Bedarf und sammelt ihre Meldungen. Nur vom JavaFX-Thread aus benutzen. */
public final class LspService {
    /** Warum es fuer eine Datei (noch) keine Sprachunterstuetzung gibt. */
    public enum Need { NOTHING, INSTALL, TRUST, RUNNING }

    public record Support(Need need, ServerSpec spec, Path root, LspSession session) {
        static final Support NONE = new Support(Need.NOTHING, null, null, null);
    }

    private final SettingsStore settings;
    private final Path base;
    private final JavaServer java;
    private final List<ServerSpec> specs = new ArrayList<>();
    private final Map<String, LspSession> sessions = new LinkedHashMap<>();
    private final ObservableMap<Path, List<Diagnostic>> diagnostics = FXCollections.observableHashMap();
    private final ReadOnlyLongWrapper stateVersion = new ReadOnlyLongWrapper();
    private Function<WorkspaceEdit, Boolean> editor = e -> false;

    public LspService(SettingsStore settings, Path base) {
        this.settings = settings;
        this.base = base;
        java = new JavaServer(base, () -> settings.get().lsp.javaHome);
        register(java.spec());
        new BuiltinServers(base).all().forEach(this::register);
        settings.onChange(s -> {
            if (!s.lsp.enabled && !sessions.isEmpty()) restart(); // abgeschaltet: auch die laufenden beenden
        });
    }

    /** Spaeter angemeldete Server haben Vorrang. */
    public void register(ServerSpec spec) {
        specs.add(0, spec);
    }

    public List<ServerSpec> specs() { return List.copyOf(specs); }
    public JavaServer java() { return java; }

    public Support supportFor(Path file, String languageId) {
        if (!settings.get().lsp.enabled) return Support.NONE;
        ServerSpec spec = specs.stream().filter(s -> s.languages().contains(languageId)).findFirst().orElse(null);
        if (spec == null) return Support.NONE;
        Path root = findRoot(file, spec.rootMarkers());
        LspSession running = sessions.get(key(spec, root));
        if (running != null) return new Support(Need.RUNNING, spec, root, running);
        Optional<List<String>> command = spec.command().apply(root);
        if (command.isEmpty()) return new Support(Need.INSTALL, spec, root, null);
        if (spec.runsProject() && !trusted(root)) return new Support(Need.TRUST, spec, root, null);
        LspSession s = new LspSession(spec, root, this);
        sessions.put(key(spec, root), s);
        s.start(command.get(), base.resolve("logs").resolve(spec.id() + ".log"));
        return new Support(Need.RUNNING, spec, root, s);
    }

    private static String key(ServerSpec spec, Path root) {
        return spec.id() + "@" + root.toString().toLowerCase(Locale.ROOT);
    }

    /**
     * Aeusserster Ordner mit einer Projektdatei, hoechstens bis zur Grenze des Git-Repositorys:
     * Bei Maven-Modulen zaehlt das Elternprojekt. Ohne Projektdatei der Ordner der Datei.
     */
    static Path findRoot(Path file, List<String> markers) {
        Path stop = GitService.findRoot(file.getParent()).orElse(null);
        Path found = null;
        for (Path p = file.getParent(); p != null; p = p.getParent()) {
            Path dir = p;
            if (PathUtil.neverAProject(dir)) break;
            if (markers.stream().anyMatch(m -> contains(dir, m))) found = p;
            else if (found != null && stop == null) break;
            if (p.equals(stop)) break;
        }
        return found != null ? found : file.getParent();
    }

    /** @param marker Dateiname oder Muster wie {@code *.sln} */
    private static boolean contains(Path dir, String marker) {
        if (!marker.startsWith("*")) return Files.exists(dir.resolve(marker));
        try (DirectoryStream<Path> s = Files.newDirectoryStream(dir, marker)) {
            return s.iterator().hasNext();
        } catch (IOException e) {
            return false;
        }
    }

    /** Hat man diesem Ordner oder einem darueber vertraut? Gilt fuer Sprachserver, Git und den Debugger. */
    public boolean isTrusted(Path root) {
        return trusted(root);
    }

    private boolean trusted(Path root) {
        return settings.get().lsp.trusted.stream().anyMatch(t -> {
            try {
                return root.startsWith(Path.of(t));
            } catch (InvalidPathException e) {
                return false; // von Hand eingetragener Unsinn
            }
        });
    }

    public void trust(Path root) {
        settings.update(s -> s.lsp.trusted.add(root.toString()));
    }

    /** Beendet alle Server; beim naechsten Zugriff starten sie neu. */
    public void restart() {
        shutdown();
        diagnostics.clear();
        stateChanged();
    }

    public void shutdown() {
        sessions.values().forEach(LspSession::stop);
        sessions.clear();
    }

    /** Beendet einen Server, dessen Projekt seit einer Weile keine offene Datei mehr hat. Java belegt sonst bis zu 1 GB. */
    void stopIfIdle(LspSession s) {
        if (!s.idle() || !sessions.values().remove(s)) return;
        s.stop();
        diagnostics.keySet().removeIf(p -> p.startsWith(s.root()));
        stateChanged();
    }

    public List<LspSession> sessions() {
        return List.copyOf(sessions.values());
    }

    /** Sagt allen Servern Bescheid, deren Projekt betroffen ist. */
    public void filesChanged(Map<Path, FileChangeType> changes) {
        for (LspSession s : sessions.values()) {
            Map<Path, FileChangeType> mine = new LinkedHashMap<>(changes);
            mine.keySet().removeIf(p -> !p.startsWith(s.root()));
            s.filesChanged(mine);
        }
    }

    // ---------------------------------------------------------------- Rueckmeldungen, von beliebigen Threads

    void stateChanged() {
        Platform.runLater(() -> stateVersion.set(stateVersion.get() + 1));
    }

    void diagnosticsReceived(String uri, List<Diagnostic> list) {
        toPath(uri).ifPresent(p -> Platform.runLater(() -> {
            if (list.isEmpty()) diagnostics.remove(p);
            else diagnostics.put(p, List.copyOf(list));
        }));
    }

    CompletableFuture<Boolean> applyEdit(WorkspaceEdit edit) {
        CompletableFuture<Boolean> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                done.complete(editor.apply(edit));
            } catch (RuntimeException e) {
                done.completeExceptionally(e);
            }
        });
        return done;
    }

    public static Optional<Path> toPath(String uri) {
        try {
            URI u = URI.create(uri);
            return "file".equals(u.getScheme()) ? Optional.of(Path.of(u)) : Optional.empty();
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** Wer Aenderungen an Dateien tatsaechlich ausfuehrt, siehe WorkspaceEdits. */
    public void setEditor(Function<WorkspaceEdit, Boolean> editor) {
        this.editor = editor;
    }

    public ObservableMap<Path, List<Diagnostic>> diagnostics() { return diagnostics; }

    /** Zaehlt hoch, sobald ein Server startet, fertig wird oder ausfaellt. */
    public ReadOnlyLongProperty stateVersionProperty() { return stateVersion.getReadOnlyProperty(); }

    /** LSP-Kennung zu einer Datei; weicht bei wenigen Sprachen von unserer ab. */
    public static String protocolId(String languageId, Path file) {
        String name = Texts.name(file);
        if (name.endsWith(".tsx")) return "typescriptreact";
        if (name.endsWith(".jsx")) return "javascriptreact";
        if ("c".equals(languageId)) return name.endsWith(".c") ? "c" : "cpp";
        if ("shell".equals(languageId)) return "shellscript";
        if ("css".equals(languageId) && name.endsWith(".scss")) return "scss";
        if ("css".equals(languageId) && name.endsWith(".less")) return "less";
        return languageId;
    }

    public Settings.Lsp prefs() { return settings.get().lsp; }
}
