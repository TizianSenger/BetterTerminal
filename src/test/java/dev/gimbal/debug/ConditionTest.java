package dev.gimbal.debug;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Bedingungen von Haltepunkten, ohne ein laufendes Programm. */
class ConditionTest {
    private static final Map<String, Object> VALUES = Map.of("i", 100, "name", "Ada", "leer", Condition.NULL, "an", true, "c", "x", "gast.alter()", 36L, "zahlen[1]", 4, "f", 1.5);

    private static boolean holds(String text) {
        return Condition.holds(text, name -> Optional.ofNullable(VALUES.get(name)));
    }

    private static void fails(String text, String reason) {
        String message = assertThrows(IllegalArgumentException.class, () -> holds(text), text).getMessage();
        assertTrue(message.contains(reason), message);
    }

    @Test
    void compares() {
        for (String yes : new String[]{"i == 100", "i != 99", "i>99&&i<=100", "f >= 1.5", "i > -1", "name == \"Ada\"", "name != \"Bob\"", "leer == null", "name != null", "an",
                "!(i < 5)", "i == 1 || an", "c == 'x'", "gast.alter() == 36L", "zahlen[1] == 4", "an == true", "(an || i == 1) && i == 100", "i == 1 && an || an", "\"a\\\"b\" == \"a\\\"b\""}) {
            assertTrue(holds(yes), yes);
        }
        for (String no : new String[]{"i == 1", "!an", "name == null", "an && i == 1", "i < 100", "leer != null", "name == 5"}) assertFalse(holds(no), no);
    }

    @Test
    void saysWhatIsWrong() {
        fails("i ==", "missing at the end");
        fails("x == 1", "“x” is unknown");
        fails("i", "not true or false");
        fails("(an", "“)” is missing");
        fails("an an", "unexpected “an”");
        fails("i == )", "unexpected “)”");
        fails("name < 5", "only works with numbers");
        fails("i + 1 == 2", "can't read “+ 1 == 2”");
        fails("", "can't read");
    }

    @Test
    void conditionsMoveAndSurviveARestart(@TempDir Path dir) throws Exception {
        Path store = dir.resolve("b.json");
        Path file = dir.resolve("A.java");
        Breakpoints b = new Breakpoints(store);
        b.setCondition(file, 5, " i == 3 "); // setzt den Haltepunkt gleich mit
        b.toggle(file, 9);
        assertTrue(b.has(file, 5));
        assertEquals("i == 3", b.condition(file, 5));
        b.edited(file, 2, true, 0, 2);
        assertEquals("i == 3", b.condition(file, 7), "wandert mit");
        assertEquals("", b.condition(file, 5));
        assertEquals(Map.of(7, "i == 3", 11, ""), b.snapshot().get(file));
        awaitSaved(store, 11);
        Breakpoints again = new Breakpoints(store);
        assertEquals("i == 3", again.condition(file, 7));
        assertTrue(again.has(file, 11));
        again.setCondition(file, 7, "");
        assertTrue(again.has(file, 7), "der Haltepunkt bleibt");
        again.toggle(file, 7);
        again.toggle(file, 7);
        assertEquals("", again.condition(file, 7), "neu gesetzt heisst ohne Bedingung");
        again.toggle(file, 20);
        awaitSaved(store, 20); // sonst schriebe es noch, waehrend der Ordner schon geloescht wird
        Files.writeString(store, "{\"" + file.toString().replace("\\", "\\\\") + "\": [3, null, -1, {\"line\": 4, \"condition\": \"an\"}, {}]}");
        assertEquals(Map.of(3, "", 4, "an"), new Breakpoints(store).snapshot().get(file));
    }

    /** Der Haltepunkt mit der hoechsten Zeile steht zuletzt; die Zahl allein koennte auch im Pfad vorkommen. */
    private static void awaitSaved(Path store, int line) throws Exception {
        String wanted = "(?s).*\\b" + line + "\\s*].*";
        for (int n = 0; n < 250 && !(Files.exists(store) && Files.readString(store).matches(wanted)); n++) Thread.sleep(20);
    }
}
