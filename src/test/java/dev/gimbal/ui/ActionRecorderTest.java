package dev.gimbal.ui;

import dev.gimbal.core.Json;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Welche Einstellungen sich geaendert haben, ohne ihre Werte zu nennen. */
class ActionRecorderTest {
    private static Set<String> changed(String before, String now) throws Exception {
        return ActionRecorder.changed(Json.MAPPER.readTree(before), Json.MAPPER.readTree(now));
    }

    @Test
    void namesWhatChanged() throws Exception {
        assertEquals(Set.of(), changed("{\"a\":{\"x\":1}}", "{\"a\":{\"x\":1}}"));
        assertEquals(Set.of("a.x"), changed("{\"a\":{\"x\":1,\"y\":2}}", "{\"a\":{\"x\":3,\"y\":2}}"));
        assertEquals(Set.of("a.new", "a.old"), changed("{\"a\":{\"old\":1}}", "{\"a\":{\"new\":1}}"), "dazugekommen und entfernt");
        assertEquals(Set.of("version"), changed("{\"version\":1}", "{\"version\":2}"));
    }
}
