package dev.gimbal.git;

import dev.gimbal.core.Settings;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GitPromptTest {
    private final Settings.Git prefs = new Settings.Git();

    private static GitStatus status(int staged, int unstaged, int local, int incoming) {
        List<GitStatus.Change> c = new ArrayList<>();
        for (int i = 0; i < staged; i++) c.add(new GitStatus.Change("s" + i, null, 'M', '.', GitStatus.Kind.TRACKED));
        for (int i = 0; i < unstaged; i++) c.add(new GitStatus.Change("u" + i, null, '.', 'M', GitStatus.Kind.TRACKED));
        return new GitStatus(Path.of("x"), "", "main", false, "origin/main", local, incoming, 0, "", c);
    }

    private String text(GitStatus s, boolean branchShown) {
        return String.join(" ", GitPrompt.parts(s, GitSegment.builtIn(), prefs, branchShown).stream().map(GitPrompt.Part::text).toList());
    }

    @Test
    void showsOnlyWhatIsOpen() {
        assertEquals("(main) ↑2 ↓1 1 staged 3 unstaged", text(status(1, 3, 2, 1), false));
        assertEquals("3 unstaged", text(status(0, 3, 0, 0), true));
        assertEquals("clean", text(status(0, 0, 0, 0), true));
    }

    @Test
    void followsSettings() {
        prefs.promptStyle = Settings.PromptStyle.COMPACT;
        prefs.hiddenSegments.add("local");
        prefs.segmentOrder = List.of("unstaged", "staged");
        prefs.showZero = true;
        assertEquals("~0 +1 (main) ↓0 ?0", text(status(1, 0, 2, 0), false));
    }
}
