package dev.gimbal.lsp;

import dev.gimbal.core.Activity;
import dev.gimbal.core.Async;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Startet Sprachserver bei Bedarf und sammelt ihre Meldungen. Nur vom JavaFX-Thread aus benutzen. */
public final class LspService {
    /** Warum es fuer eine Datei (noch) keine Sprachunterstuetzung gibt. */
    public enum Need { NOTHING, PREPARING, INSTALL, TRUST, RUNNING }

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
    private static final Logger LOG = Logger.getLogger(LspService.class.getName());
    /** Nach so langer Zeit wird eine Vorbereitung beim naechsten Zugriff im Hintergrund erneuert. */
    private static final long STALE_NANOS = TimeUnit.SECONDS.toNanos(5);
    private final Map<String, Prepared> prepared = new HashMap<>();
    private final Set<String> preparing = new HashSet<>();
    /** Abstuerze je Server und Projekt, fuer den Neustart von selbst. */
    private final Map<String, List<Long>> crashes = new HashMap<>();
    private Activity activity = new Activity();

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

    /**
     * Was es fuer diese Datei an Sprachunterstuetzung gibt. Blockiert nicht: Projektordner und Startbefehl (JDK,
     * Zertifikate, Programme im PATH) werden im Hintergrund gesucht, bis dahin heisst die Antwort PREPARING. Ist es
     * so weit, meldet {@link #stateVersionProperty()} eine Aenderung. Ein aelteres Ergebnis gilt weiter, waehrend es
     * im Hintergrund erneuert wird; so bemerkt Gimbal, wenn inzwischen etwas installiert wurde.
     */
    public Support supportFor(Path file, String languageId) {
        if (!settings.get().lsp.enabled) return Support.NONE;
        ServerSpec spec = specs.stream().filter(s -> s.languages().contains(languageId)).findFirst().orElse(null);
        if (spec == null) return Support.NONE;
        String where = spec.id() + "@" + String.valueOf(file.getParent()).toLowerCase(Locale.ROOT);
        Prepared p = prepared.get(where);
        if (p != null) {
            LspSession running = sessions.get(key(spec, p.root()));
            if (running != null) return new Support(Need.RUNNING, spec, p.root(), running);
        }
        if (p == null || System.nanoTime() - p.at() > STALE_NANOS) prepare(where, spec, file);
        if (p == null) return new Support(Need.PREPARING, spec, null, null);
        Path root = p.root();
        if (p.command().isEmpty()) return new Support(Need.INSTALL, spec, root, null);
        if (spec.runsProject() && !trusted(root)) return new Support(Need.TRUST, spec, root, null);
        LspSession s = new LspSession(spec, root, this);
        sessions.put(key(spec, root), s);
        List<String> command = p.command().get();
        Path log = base.resolve("logs").resolve(spec.id() + ".log");
        Activity.Task starting = activity.start("Starting " + spec.name() + " language server …");
        s.onReadyOrFailed(starting);
        Async.run(() -> s.start(command, log));
        return new Support(Need.RUNNING, spec, root, s);
    }

    /** Ergebnis der Vorbereitung im Hintergrund. */
    private record Prepared(Path root, Optional<List<String>> command, long at) {}

    private void prepare(String where, ServerSpec spec, Path file) {
        if (!preparing.add(where)) return;
        Async.run(() -> {
            Path root = findRoot(file, spec.rootMarkers());
            return new Prepared(root, spec.command().apply(root), System.nanoTime());
        }, p -> {
            preparing.remove(where);
            Prepared before = prepared.put(where, p);
            // Nur melden, wenn sich etwas geaendert hat; sonst fragen alle Editoren gleich wieder nach
            if (before == null || !before.root().equals(p.root()) || before.command().isPresent() != p.command().isPresent()) stateChanged();
        }, t -> {
            preparing.remove(where);
            LOG.log(Level.WARNING, "Sprachserver vorbereiten", t);
        });
    }

    /** Fuer Tests und den Debugger: wartet, bis die Vorbereitung fertig ist. */
    public boolean preparing() {
        return !preparing.isEmpty();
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

    /** Wohin Starts und Abstuerze gemeldet werden; die Leiste unten zeigt es an. */
    public void setActivity(Activity activity) {
        this.activity = activity;
    }

    /** So oft darf ein Server in {@link #CRASH_WINDOW_NANOS} abstuerzen, bevor Gimbal aufgibt und "Restart" anbietet. */
    static final int MAX_CRASHES = 3;
    static final long CRASH_WINDOW_NANOS = TimeUnit.MINUTES.toNanos(5);

    /**
     * Ein Server ist von selbst beendet (abgestuerzt). Gimbal startet ihn neu, indem es die Sitzung vergisst: Die
     * Editoren fragen gleich wieder nach und starten ihn dabei. Stuerzt er zu oft ab, bleibt er aus.
     */
    void crashed(LspSession s) {
        Platform.runLater(() -> {
            String k = key(s.spec(), s.root());
            if (sessions.get(k) != s) return; // inzwischen beendet oder ersetzt
            List<Long> times = crashes.computeIfAbsent(k, x -> new ArrayList<>());
            long now = System.nanoTime();
            times.removeIf(t -> now - t > CRASH_WINDOW_NANOS);
            times.add(now);
            if (times.size() > MAX_CRASHES) {
                activity.start(s.spec().name() + " language server").failed(s.spec().name() + " language server keeps crashing, not restarting it");
                return; // die Sitzung bleibt als FAILED stehen, das Band im Editor bietet "Restart" an
            }
            activity.note(s.spec().name() + " language server " + s.message() + ", restarting it");
            sessions.remove(k);
            diagnostics.keySet().removeIf(p -> p.startsWith(s.root()));
            stateChanged();
        });
    }

    /** Beendet alle Server; beim naechsten Zugriff starten sie neu. */
    public void restart() {
        shutdown();
        prepared.clear();
        crashes.clear();
        diagnostics.clear();
        activity.note("Restarted the language servers");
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
