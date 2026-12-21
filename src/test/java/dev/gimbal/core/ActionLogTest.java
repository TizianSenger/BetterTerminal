package dev.gimbal.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/** Das Protokoll der Bedienschritte. */
class ActionLogTest {
    @TempDir
    Path dir;

    @Test
    void writesOneLinePerStepInOrder() throws Exception {
        ActionLog log = new ActionLog(dir.resolve("logs"), () -> true);
        for (int i = 0; i < 100; i++) log.log("step " + i);
        log.flush();
        List<String> lines = Files.readAllLines(log.file());
        assertEquals(100, lines.size());
        for (int i = 0; i < 100; i++) assertTrue(lines.get(i).endsWith("  step " + i), lines.get(i));
        assertTrue(lines.get(0).matches("\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d  step 0"), lines.get(0));
        assertEquals(lines.subList(100 - ActionLog.KEEP, 100), log.recent(), "im Speicher nur die letzten");
        log.close();
    }

    @Test
    void switchedOffItKeepsNothing() {
        AtomicBoolean on = new AtomicBoolean(false);
        ActionLog log = new ActionLog(dir, on::get);
        log.log("secret");
        log.flush();
        assertEquals(List.of(), log.recent());
        assertFalse(Files.exists(log.file()));
        on.set(true);
        log.log("visible");
        log.close();
        assertTrue(Files.exists(log.file()), "wirkt sofort, ohne Neustart");
    }

    @Test
    void startsANewFileWhenTheOldOneIsFull() throws Exception {
        ActionLog log = new ActionLog(dir, () -> true, 200);
        for (int i = 0; i < 30; i++) log.log("step " + i);
        log.close();
        assertTrue(Files.size(log.file()) < 300);
        assertTrue(Files.size(dir.resolve("actions-old.log")) < 300);
        assertTrue(Files.readString(log.file()).endsWith("step 29" + System.lineSeparator()));
    }

    @Test
    void hidesCredentialsAndKeepsOneLine() {
        assertEquals("Git: failed, https://***@github.com/a/b not found",
                ActionLog.clean("Git: failed, https://me:ghp_token@github.com/a/b\r\n  not found\n"));
        assertEquals("see https://github.com/@me", ActionLog.clean("see https://github.com/@me"), "kein Zugang, nur ein @ im Pfad");
        assertEquals(300, ActionLog.clean("x".repeat(1000)).length());
    }

    @Test
    void afterClosingAndWithoutAFolderNothingBreaks() throws Exception {
        ActionLog closed = new ActionLog(dir, () -> true);
        closed.close();
        closed.log("late");
        closed.flush();
        assertEquals(1, closed.recent().size());
        Path file = Files.writeString(dir.resolve("file"), "");
        ActionLog broken = new ActionLog(file, () -> true);
        broken.log("nowhere to go");
        broken.close();
        assertEquals(1, broken.recent().size());
    }
}
