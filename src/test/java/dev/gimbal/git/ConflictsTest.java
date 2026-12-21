package dev.gimbal.git;

import dev.gimbal.git.Conflicts.Choice;
import dev.gimbal.git.Conflicts.Conflict;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Konfliktmarken lesen und die Datei nach den Entscheidungen zusammensetzen. */
class ConflictsTest {
    private static final String TWO = """
            kopf
            <<<<<<< HEAD
            rot
            =======
            blau
            gruen
            >>>>>>> feature
            mitte
            <<<<<<< HEAD
            =======
            neu
            >>>>>>> feature
            ende
            """;

    @Test
    void readsBothSidesAndTheirLabels() {
        List<Conflict> all = Conflicts.conflicts(Conflicts.parse(TWO));
        assertEquals(2, all.size());
        assertEquals(new Conflict("rot\n", null, "blau\ngruen\n", "HEAD", "feature"), all.get(0));
        assertEquals("", all.get(1).ours(), "eine Seite darf leer sein");
        assertTrue(Conflicts.hasConflicts(TWO));
        assertFalse(Conflicts.hasConflicts("nur Text\n======= kein Konflikt\n"));
    }

    @Test
    void choicesBuildTheFile() {
        List<Conflicts.Part> parts = Conflicts.parse(TWO);
        assertEquals("kopf\nrot\nmitte\nneu\nende\n", Conflicts.resolve(parts, List.of(Choice.OURS, Choice.THEIRS)));
        assertEquals("kopf\nrot\nblau\ngruen\nmitte\nende\n", Conflicts.resolve(parts, List.of(Choice.BOTH, Choice.OURS)));
        assertEquals("kopf\nblau\ngruen\nrot\nmitte\nneu\nende\n", Conflicts.resolve(parts, List.of(Choice.BOTH_THEIRS_FIRST, Choice.BOTH)));
        // Offene Konflikte behalten ihre Marken, damit beim Speichern nichts verloren geht
        assertEquals(TWO, Conflicts.resolve(parts, Arrays.asList(null, null)));
        assertTrue(Conflicts.resolve(parts, Arrays.asList(Choice.OURS, null)).contains("<<<<<<< HEAD\n=======\nneu\n>>>>>>> feature\n"));
    }

    @Test
    void knowsTheCommonBase() {
        String diff3 = "a\n<<<<<<< ours\nx = 2\n||||||| base\nx = 1\n=======\nx = 3\n>>>>>>> theirs\n";
        Conflict c = Conflicts.conflicts(Conflicts.parse(diff3)).get(0);
        assertEquals("x = 1\n", c.base());
        assertEquals("a\nx = 1\n", Conflicts.resolve(Conflicts.parse(diff3), List.of(Choice.BASE)));
    }

    @Test
    void incompleteMarkersAreJustText() {
        String broken = "<<<<<<< HEAD\nnur halb\n";
        assertFalse(Conflicts.hasConflicts(broken));
        assertEquals(broken, Conflicts.resolve(Conflicts.parse(broken), List.of()));
        String noEnd = "x\n<<<<<<< a\n1\n=======\n2";
        assertEquals(noEnd, Conflicts.resolve(Conflicts.parse(noEnd), List.of()));
    }

    @Test
    void knowsWhereConflictsAre() {
        List<Conflicts.Place> two = Conflicts.places(TWO);
        assertEquals(2, two.size());
        List<String> lines = TWO.lines().toList();
        for (Conflicts.Place p : two) {
            assertTrue(lines.get(p.first()).startsWith("<<<<<<<"));
            assertEquals("=======", lines.get(p.middle()));
            assertTrue(lines.get(p.last()).startsWith(">>>>>>>"));
            assertEquals(-1, p.base());
        }
        assertEquals("rot\n", two.get(0).conflict().ours());
        assertEquals(2, Conflicts.places("<<<<<<< a\n1\n||||||| b\n0\n=======\n2\n>>>>>>> c\n").get(0).base());
        assertEquals(List.of(), Conflicts.places("nur Text\n"));
    }

    @Test
    void conflictAtTheEndWithoutNewline() {
        String text = "<<<<<<< a\n1\n=======\n2\n>>>>>>> b";
        assertEquals("2\n", Conflicts.resolve(Conflicts.parse(text), List.of(Choice.THEIRS)));
    }
}
