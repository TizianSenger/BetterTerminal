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
    /** Projektgruppen: Stand jedes ihrer Repositorys, in der Reihenfolge der Gruppe. */
    private final Map<Path, List<GitStatus>> repos = new HashMap<>();
    private List<Path> spaces = List.of();
    private boolean loading;

    /** @param owner abgefragt wird nur, solange dieses Element in einem Fenster steht */
    SpaceGit(GitMonitor monitor, Node owner, Runnable onChanged) {
        this.monitor = monitor;
        this.onChanged = onChanged;
        monitor.statusProperty().addListener((o, before, now) -> {
            if (now == null) return;
            if (!now.equals(known.put(now.root(), now)) | updateGroup(now)) onChanged.run();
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

    /** Bei einer Projektgruppe die Staende all ihrer Repositorys, sonst leer. */
    List<GitStatus> repos(Path space) {
        return repos.getOrDefault(space, List.of());
    }

    /** Der laufend beobachtete Stand gehoert zu einer Gruppe: dort ersetzen. @return ob sich etwas geaendert hat */
    private boolean updateGroup(GitStatus now) {
        boolean changed = false;
        for (Map.Entry<Path, List<GitStatus>> e : repos.entrySet()) {
            List<GitStatus> list = new java.util.ArrayList<>(e.getValue());
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).root().equals(now.root()) && !list.get(i).equals(now)) {
                    list.set(i, now);
                    changed = true;
                }
            }
            e.setValue(List.copyOf(list));
        }
        return changed;
    }

    /** Welche Projekte offen sind; neue werden gleich abgefragt. */
    void watch(List<Path> open) {
        boolean more = open.stream().anyMatch(s -> !spaces.contains(s));
        spaces = List.copyOf(open);
        known.keySet().retainAll(spaces);
        repos.keySet().retainAll(spaces);
        if (more) load();
    }

    private void load() {
        if (loading) return;
        loading = true;
        List<Path> asked = spaces;
        Async.run(() -> {
            Map<Path, GitStatus> found = new HashMap<>();
            Map<Path, List<GitStatus>> groups = new HashMap<>();
            for (Path space : asked) {
                if (Spaces.HOME.equals(space)) continue;
                java.util.Optional<dev.gimbal.core.ProjectGroup> group = dev.gimbal.core.ProjectGroups.byFile(space);
                if (group.isEmpty()) {
                    GitService.quietStatus(space).ifPresent(s -> found.put(space, s));
                    continue;
                }
                // Eine Projektgruppe: jedes Repository einzeln; der erste Stand dient als Kurzfassung
                List<GitStatus> all = new java.util.ArrayList<>();
                for (Path folder : group.get().folders()) GitService.quietStatus(folder).ifPresent(all::add);
                if (all.isEmpty()) continue;
                found.put(space, all.get(0));
                groups.put(space, List.copyOf(all));
            }
            return java.util.Map.entry(found, groups);
        }, result -> {
            Map<Path, GitStatus> found = new HashMap<>(result.getKey());
            Map<Path, List<GitStatus>> groups = result.getValue();
            loading = false;
            GitStatus live = monitor.status();
            if (live != null && dev.gimbal.core.ProjectGroups.byFile(live.root()).isEmpty()) found.put(live.root(), live); // neuer als die Abfrage eben
            found.keySet().retainAll(spaces);
            groups.keySet().retainAll(spaces);
            boolean changed = !found.equals(known) || !groups.equals(repos);
            known.clear();
            known.putAll(found);
            repos.clear();
            repos.putAll(groups);
            if (live != null) updateGroup(live);
            if (changed) onChanged.run();
            if (!asked.containsAll(spaces)) load();
        }, t -> loading = false);
    }
}
