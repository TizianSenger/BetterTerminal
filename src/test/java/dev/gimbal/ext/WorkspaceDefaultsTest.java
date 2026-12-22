package dev.gimbal.ext;

import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Was eine Erweiterung bekommt, wenn ihr Fenster nur das Noetigste kann: die Vorgaben von Workspace. */
class WorkspaceDefaultsTest {
    @Test
    void defaultsFallBackToTheBasics() {
        List<String> calls = new ArrayList<>();
        InvocationHandler h = (proxy, method, args) -> {
            if (method.isDefault()) return InvocationHandler.invokeDefault(proxy, method, args);
            calls.add(method.getName());
            if (method.getReturnType() == Optional.class) return Optional.of("antwort");
            if (method.getReturnType() == boolean.class) return false;
            return null;
        };
        Workspace w = (Workspace) Proxy.newProxyInstance(Workspace.class.getClassLoader(), new Class<?>[]{Workspace.class}, h);
        w.bringToFront(null);
        w.openFile(Path.of("a.txt"), 3, 1, 2);
        assertTrue(w.saveAll());
        assertTrue(w.editorText(Path.of("a.txt")).isEmpty());
        assertFalse(w.renameClass(Path.of("A.java"), "B", () -> { }));
        w.editInEditor(Path.of("a.txt"), List.of());
        w.openProject(Path.of("projekt"));
        assertFalse(w.isProjectOpen(Path.of("projekt")));
        w.openAsText(Path.of("b.bin"));
        assertEquals(Optional.of("antwort"), w.promptSecret("Passwort", "bitte"));
        assertTrue(calls.containsAll(List.of("openFile", "openTerminal", "prompt")), calls.toString());
    }
}
