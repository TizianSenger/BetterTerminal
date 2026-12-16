package dev.gimbal.core;

import dev.gimbal.Fx;
import dev.gimbal.core.AppCommand.Scope;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CommandRegistryTest {
    @BeforeAll
    static void fx() {
        Fx.start(); // KeyCombination fragt das Toolkit nach der Kurzbefehl-Taste
    }

    private static KeyEvent ctrlShiftF() {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F, true, true, false, false);
    }

    @Test
    void scopedShortcutsWinInTheirPlace(@TempDir Path dir) {
        SettingsStore store = new SettingsStore(dir.resolve("s.json"));
        CommandRegistry r = new CommandRegistry(store);
        AppCommand search = new AppCommand("search", "Search", "", "Ctrl+Shift+F", () -> {});
        AppCommand find = new AppCommand("find", "Find in terminal", "", "Ctrl+Shift+F", Scope.TERMINAL, () -> {});
        AppCommand rename = new AppCommand("rename", "Rename", "", "F2", Scope.EDITOR, () -> {});
        r.register(search);
        r.register(find);
        r.register(rename);

        assertEquals(find, r.match(ctrlShiftF(), Scope.TERMINAL).orElseThrow());
        assertEquals(search, r.match(ctrlShiftF(), Scope.EDITOR).orElseThrow());
        assertEquals(search, r.match(ctrlShiftF(), null).orElseThrow());
        KeyEvent f2 = new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F2, false, false, false, false);
        assertTrue(r.match(f2, null).isEmpty(), "F2 gilt nur im Editor");
        assertEquals(rename, r.match(f2, Scope.EDITOR).orElseThrow());

        KeyCombination combo = KeyCombination.valueOf("Ctrl+Shift+F");
        assertTrue(r.conflict(search, combo).isEmpty(), "anderer Bereich ist kein Konflikt");
        assertEquals(find, r.shadowed(search, combo).orElseThrow());
        assertEquals(search, r.shadowed(find, combo).orElseThrow());
        assertEquals(search, r.shadowed(rename, combo).orElseThrow(), "im Editor wuerde es die Suche verdecken");
        assertTrue(r.shadowed(rename, KeyCombination.valueOf("F2")).isEmpty());

        store.update(s -> s.keybindings.put("rename", "Ctrl+R"));
        assertEquals("Ctrl+R", r.displayShortcut("rename"));
        assertEquals(rename, r.conflict(new AppCommand("x", "X", "", "", Scope.EDITOR, () -> {}), KeyCombination.valueOf("Ctrl+R")).orElseThrow());
        assertEquals("", r.displayShortcut("gibtsnicht"));
        assertTrue(r.get("rename").isPresent());
    }
}
