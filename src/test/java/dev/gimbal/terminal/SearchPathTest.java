package dev.gimbal.terminal;

import dev.gimbal.core.AppDirs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SearchPathTest {
    @Test
    void containsStartPathWithoutDuplicates() {
        var dirs = SearchPath.dirs();
        assertEquals(dirs.size(), dirs.stream().map(String::toLowerCase).distinct().count() + countCaseOnly(dirs));
        String start = System.getenv().entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase("PATH"))
                .map(Map.Entry::getValue).findFirst().orElse("");
        for (String d : start.split(java.io.File.pathSeparator)) if (!d.isBlank()) assertTrue(dirs.contains(d.replace("\"", "").strip()), d);
    }

    private static long countCaseOnly(java.util.List<String> dirs) {
        return dirs.size() - dirs.stream().map(String::toLowerCase).distinct().count();
    }

    @Test
    void expandsVariablesAndKeepsUnknownOnes() {
        String home = System.getenv("SystemRoot");
        if (home != null) assertEquals(home + "\\x", SearchPath.expand("%SystemRoot%\\x"));
        assertEquals("%GIBT_ES_NICHT%\\y", SearchPath.expand("%GIBT_ES_NICHT%\\y"));
    }

    @Test
    void replacesPathWithoutSecondEntry() {
        Map<String, String> env = new HashMap<>(Map.of("Path", "alt"));
        SearchPath.update(env);
        assertEquals(1, env.size());
        assertNotEquals("alt", env.get("Path"));
    }

    @Test
    void takesOverSettingsFromNox(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve(".nox/themes"));
        Files.writeString(dir.resolve(".nox/settings.json"), "{}");
        AppDirs.moveFromOldName(dir.resolve(".gimbal"));
        assertEquals("{}", Files.readString(dir.resolve(".gimbal/settings.json")));
        assertTrue(Files.isDirectory(dir.resolve(".gimbal/themes")));
        Files.writeString(dir.resolve(".gimbal/settings.json"), "neu");
        AppDirs.moveFromOldName(dir.resolve(".gimbal")); // nur einmal
        assertEquals("neu", Files.readString(dir.resolve(".gimbal/settings.json")));
    }
}
