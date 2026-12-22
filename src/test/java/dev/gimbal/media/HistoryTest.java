package dev.gimbal.media;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HistoryTest {
    @Test
    void amendChangesOnlyTheStateTheLastChangeMade() {
        History<String> h = new History<>("a");
        h.push("b");
        h.amend("b2");
        assertEquals("b2", h.now());
        h.undo();
        assertEquals("a", h.now());
        // Gleich nach Rueckgaengig: ein eigener Stand, "a" bleibt erhalten
        h.amend("c");
        assertEquals("c", h.now());
        h.undo();
        assertEquals("a", h.now());
        assertFalse(h.canRedo() && h.after().equals("b2"), "was rueckgaengig gemacht war, ist weg");
    }

    @Test
    void amendRightAtTheStartKeepsTheStart() {
        History<String> h = new History<>("start");
        h.amend("x");
        assertTrue(h.canUndo());
        h.undo();
        assertEquals("start", h.now());
    }

    @Test
    void amendAfterRedoIsItsOwnStep() {
        History<String> h = new History<>("a");
        h.push("b");
        h.undo();
        h.redo();
        h.amend("b2");
        h.undo();
        assertEquals("b", h.now());
    }
}
