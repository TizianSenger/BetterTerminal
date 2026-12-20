package dev.gimbal.ui;

import dev.gimbal.core.Async;
import dev.gimbal.git.GitMonitor;
import dev.gimbal.git.GitService;
import dev.gimbal.git.GitStatus;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.Node;
import javafx.util.Duration;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Git-Stand aller offenen Projekte, fuer ihre Kacheln. Das aktive Projekt beobachtet der {@link GitMonitor} laufend, die
 * anderen fragt diese Klasse gelegentlich ab, solange das Fenster vorn ist.
 */
final class SpaceGit {
    private static final double SECONDS = 20;

    private final GitMonitor monitor;
    private final Runnable onChanged;
    private final Map<Path, GitStatus> known = new HashMap<>();
    private List<Path> spaces = List.of();
    private boolean loading;

    /** @param owner abgefragt wird nur, solange dieses Element in einem Fenster steht */
    SpaceGit(GitMonitor monitor, Node owner, Runnable onChanged) {
        this.monitor = monitor;
        this.onChanged = onChanged;
        monitor.statusProperty().addListener((o, before, now) -> {
            if (now != null && !now.equals(known.put(now.root(), now))) onChanged.run();
        });
        Timeline timer = new Timeline(new KeyFrame(Duration.seconds(SECONDS), e -> {
            if (owner.getScene() != null && owner.getScene().getWindow() != null && owner.getScene().getWindow().isFocused()) load();
        }));
        timer.setCycleCount(Animation.INDEFINITE);
        Ui.whileShown(owner, () -> {
            timer.play();
            return timer::stop;
        });
    }

    Optional<GitStatus> of(Path space) {
        return Optional.ofNullable(known.get(space));
    }

    /** Welche Projekte offen sind; neue werden gleich abgefragt. */
    void watch(List<Path> open) {
        boolean more = open.stream().anyMatch(s -> !spaces.contains(s));
        spaces = List.copyOf(open);
        known.keySet().retainAll(spaces);
        if (more) load();
    }

    private void load() {
        if (loading) return;
        loading = true;
        List<Path> asked = spaces;
        Async.run(() -> {
            Map<Path, GitStatus> found = new HashMap<>();
            for (Path space : asked) {
                if (Spaces.HOME.equals(space)) continue;
                // Eine Projektgruppe zeigt den Stand ihres ersten Repositorys; alle stehen im Git-Panel
                Path repo = dev.gimbal.core.ProjectGroups.byFile(space).map(g -> g.folders().get(0)).orElse(space);
                GitService.quietStatus(repo).ifPresent(s -> found.put(space, s));
            }
            return found;
        }, found -> {
            loading = false;
            GitStatus live = monitor.status();
            if (live != null && dev.gimbal.core.ProjectGroups.byFile(live.root()).isEmpty()) found.put(live.root(), live); // neuer als die Abfrage eben
            found.keySet().retainAll(spaces);
            boolean changed = !found.equals(known);
            known.clear();
            known.putAll(found);
            if (changed) onChanged.run();
            if (!asked.containsAll(spaces)) load();
        }, t -> loading = false);
    }
}
