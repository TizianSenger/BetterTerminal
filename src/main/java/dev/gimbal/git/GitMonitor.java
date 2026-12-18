package dev.gimbal.git;

import dev.gimbal.core.Async;
import dev.gimbal.core.SettingsStore;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.util.Duration;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Haelt den Git-Status des aktuellen Ordners aktuell. Fragt nach, wenn die Shell einen Befehl beendet hat,
 * das Fenster den Fokus bekommt und regelmaessig, solange das Fenster vorne ist.
 */
public final class GitMonitor {
    private static final Logger LOG = Logger.getLogger(GitMonitor.class.getName());

    private final SettingsStore settings;
    private final ReadOnlyObjectWrapper<GitStatus> status = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyObjectWrapper<Path> directory = new ReadOnlyObjectWrapper<>();
    private final ReadOnlyObjectWrapper<Path> untrusted = new ReadOnlyObjectWrapper<>();
    private final Map<Path, Long> lastFetch = new HashMap<>();
    private final Timeline timer = new Timeline();
    private boolean loading;
    private boolean again;
    private boolean windowFocused = true;
    private int seconds;

    public GitMonitor(SettingsStore settings) {
        this.settings = settings;
    }

    public void start() {
        timer.getKeyFrames().setAll(new KeyFrame(Duration.seconds(1), e -> tick()));
        timer.setCycleCount(Animation.INDEFINITE);
        timer.play();
    }

    public void stop() {
        timer.stop();
    }

    private void tick() {
        if (!windowFocused || status.get() == null) return;
        if (++seconds >= settings.get().git.refreshSeconds) {
            seconds = 0;
            refresh();
        }
        autoFetch(status.get().root());
    }

    public void setWindowFocused(boolean focused) {
        windowFocused = focused;
        if (focused) refresh();
    }

    public void setDirectory(Path dir) {
        if (Objects.equals(dir, directory.get())) return;
        directory.set(dir);
        refresh();
    }

    /** Laeuft schon eine Abfrage, folgt danach genau eine weitere. */
    public void refresh() {
        Path dir = directory.get();
        if (dir == null) return;
        if (loading) {
            again = true;
            return;
        }
        loading = true;
        Async.run(() -> {
            Path root = GitService.findRoot(dir).orElse(null);
            return root == null ? null : GitService.status(root);
        }, s -> done(dir, s, null), t -> {
            LOG.log(Level.FINE, "git status fehlgeschlagen", t);
            done(dir, null, t instanceof GitService.Untrusted u ? u.root() : null);
        });
    }

    private void done(Path dir, GitStatus s, Path notTrusted) {
        loading = false;
        if (dir.equals(directory.get())) {
            untrusted.set(notTrusted);
            status.set(s);
        }
        if (again || !dir.equals(directory.get())) {
            again = false;
            refresh();
        }
    }

    private void autoFetch(Path root) {
        if (!settings.get().git.autoFetch) return;
        long now = System.currentTimeMillis();
        long interval = settings.get().git.autoFetchMinutes * 60_000L;
        Long last = lastFetch.get(root);
        if (last != null && now - last < interval) return;
        lastFetch.put(root, now);
        Async.run(() -> {
            if (GitService.hasRemote(root)) GitService.quietFetch(root);
            return null;
        }, x -> refresh(), t -> LOG.log(Level.FINE, "Automatischer Abruf fehlgeschlagen: " + root, t));
    }

    public ReadOnlyObjectProperty<GitStatus> statusProperty() { return status.getReadOnlyProperty(); }

    /** Repository, das Gimbal nicht anfasst, bis man ihm vertraut; null = keins. */
    public ReadOnlyObjectProperty<Path> untrustedProperty() { return untrusted.getReadOnlyProperty(); }
    public GitStatus status() { return status.get(); }
    public Path directory() { return directory.get(); }
}
