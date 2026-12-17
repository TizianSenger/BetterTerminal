package dev.gimbal.git;

import java.nio.file.Path;
import java.util.List;

/**
 * Momentaufnahme eines Repositorys.
 *
 * @param head            Hash des aktuellen Commits, leer ohne Commit
 * @param localCommits    eigene Commits, die noch nicht hochgeladen sind
 * @param incomingCommits Commits auf dem Server, die lokal fehlen (Stand des letzten Fetch)
 * @param operation       laufender Vorgang wie "Merge" oder "Rebase", sonst leer
 */
public record GitStatus(Path root, String head, String branch, boolean detached, String upstream,
                        int localCommits, int incomingCommits, int stashes, String operation,
                        List<Change> changes) {

    public enum Kind { TRACKED, UNTRACKED, CONFLICT }

    /**
     * @param index    Status im Index ('.' = unveraendert)
     * @param worktree Status im Arbeitsverzeichnis ('.' = unveraendert)
     */
    public record Change(String path, String originalPath, char index, char worktree, Kind kind) {
        public boolean staged() {
            return kind == Kind.TRACKED && index != '.';
        }

        public boolean unstaged() {
            return kind == Kind.TRACKED && worktree != '.';
        }
    }

    public List<Change> staged() {
        return changes.stream().filter(Change::staged).toList();
    }

    public List<Change> unstaged() {
        return changes.stream().filter(Change::unstaged).toList();
    }

    public List<Change> untracked() {
        return changes.stream().filter(c -> c.kind == Kind.UNTRACKED).toList();
    }

    public List<Change> conflicts() {
        return changes.stream().filter(c -> c.kind == Kind.CONFLICT).toList();
    }

    public boolean hasUpstream() {
        return !upstream.isEmpty();
    }

    public GitStatus withLocalCommits(int n) {
        return new GitStatus(root, head, branch, detached, upstream, n, incomingCommits, stashes, operation, changes);
    }
}
