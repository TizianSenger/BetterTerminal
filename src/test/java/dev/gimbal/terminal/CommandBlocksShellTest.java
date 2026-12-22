package dev.gimbal.terminal;

import dev.gimbal.Fx;
import dev.gimbal.core.Settings;
import dev.gimbal.core.SettingsStore;
import dev.gimbal.terminal.CommandBlocks.Block;
import dev.gimbal.terminal.CommandBlocks.State;
import dev.gimbal.terminal.ShellProfile.Kind;
import dev.gimbal.theme.ThemeManager;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Bloecke mit echten Shells: Stimmen Zeilen, Befehl, Ausgabe und Ergebnis, auch nach neuer Breite und cls? */
class CommandBlocksShellTest {
    @TestFactory
    // Nicht aufraeumen: Eine Shell, die gerade erst endet, haelt den Ordner unter Windows noch einen Moment fest
    Stream<DynamicTest> realShells(@TempDir(cleanup = org.junit.jupiter.api.io.CleanupMode.NEVER) Path dir) {
        Fx.start();
        ShellRegistry shells = new ShellRegistry();
        shells.detect(Path.of(System.getProperty("java.io.tmpdir"), "gimbal-shell-test"));
        // WSL laeuft nicht auf jedem Rechner; dasselbe Skript in Git Bash, mit einem nachgebauten wslpath
        Stream<ShellProfile> likeWsl = shells.all().stream().filter(p -> p.kind() == Kind.BASH).map(p -> {
            Map<String, String> env = new java.util.HashMap<>(p.env());
            env.put("PROMPT_COMMAND", "__code=$?; wslpath() { cygpath \"$@\"; }; (exit $__code); " + ShellScripts.WSL);
            env.put("GIMBAL_SHELL", System.getProperty("java.io.tmpdir").replace('\\', '/') + "/gimbal-shell-test");
            return new ShellProfile("wsl-test", "wie WSL", p.icon(), Kind.WSL, p.command(), env);
        });
        return Stream.concat(shells.all().stream().filter(ShellProfile::integrated), Stream.concat(likeWsl, LinuxShells.of(shells.all())))
                .map(p -> DynamicTest.dynamicTest(p.name(), () -> drive(p, dir.toRealPath())));
    }

    private static List<Block> blocks(TerminalView v) {
        return v.blocks().stream().filter(b -> !b.running()).toList();
    }

    private static void run(TerminalView v, String command, int expected) throws Exception {
        Fx.await("Prompt vor " + command, 20, () -> v.session().isAtPrompt());
        Fx.run(() -> assertTrue(v.session().runCommand(command)));
        Fx.await("fertig: " + command + ", Bloecke " + v.blocks(), 30, () -> blocks(v).size() == expected && v.session().isAtPrompt());
        Thread.sleep(150); // der neue Prompt wird noch geschrieben
    }

    private void drive(ShellProfile p, Path dir) throws Exception {
        TerminalView v = Fx.get(() -> new TerminalView(new Settings(), new ThemeManager(new SettingsStore(dir.resolve("s.json")), dir).current()));
        Stage stage = Fx.get(() -> {
            Stage s = new Stage();
            s.setScene(new Scene(v, 900, 500));
            s.show();
            return s;
        });
        Fx.run(() -> {
            TerminalSession s = v.open(p, Map.of(), dir);
            s.setOnCommandStarted(v::commandStarted);
            s.setOnCommandFinished(r -> v.commandFinished(r, p.kind() != Kind.CMD));
            s.start(code -> { });
        });
        try {
            run(v, "echo hallo-block", 1);
            run(v, p.kind() != Kind.POWERSHELL && p.kind() != Kind.CMD ? "bash -c \"exit 3\"" : "cmd /c exit 3", 2);
            String lang = "echo " + "lang".repeat(40);
            run(v, lang, 3);
            List<Block> b = blocks(v);
            assertEquals("echo hallo-block", b.get(0).command());
            assertEquals(lang, b.get(2).command(), "umgebrochene Befehlszeile");
            Fx.run(() -> {
                assertEquals("hallo-block", v.outputOf(b.get(0)).strip());
                assertEquals("lang".repeat(40), v.outputOf(b.get(2)).strip());
            });
            assertEquals(p.kind() == Kind.CMD ? State.UNKNOWN : State.FAILED, b.get(1).state());
            if (p.kind() != Kind.CMD) assertEquals(3, b.get(1).exitCode());
            for (int i = 1; i < b.size(); i++) assertEquals(b.get(i - 1).last() + 1, b.get(i).first(), "Bloecke schliessen aneinander an");

            Fx.run(() -> {
                v.stepBlock(-1);
                assertEquals(lang, v.currentBlock().orElseThrow().command());
                v.stepBlock(-1);
                assertEquals(3, v.currentBlock().orElseThrow().exitCode() + (p.kind() == Kind.CMD ? 3 : 0));
                v.stepBlock(1);
                v.stepBlock(1);
            });

            Fx.run(() -> stage.setWidth(620));
            Thread.sleep(1200);
            List<Block> moved = blocks(v);
            assertEquals(List.of("echo hallo-block", b.get(1).command(), lang), moved.stream().map(Block::command).toList(), "nach neuer Breite");
            Fx.run(() -> {
                assertEquals("hallo-block", v.outputOf(moved.get(0)).strip());
                assertEquals("lang".repeat(40), v.outputOf(moved.get(2)).strip(), "ohne den neuen Prompt");
            });

            run(v, "echo weiter", 4);
            List<Block> after = blocks(v);
            for (int i = 1; i < after.size(); i++) {
                assertEquals(after.get(i - 1).last() + 1, after.get(i).first(), "auch nach neuer Breite ohne Luecke: " + after);
            }
            assertEquals(after.get(0).above(), after.get(3).above(), "der ganze Prompt gehoert zum neuen Befehl");

            run(v, p.kind() != Kind.POWERSHELL && p.kind() != Kind.CMD ? "clear" : "cls", 0);
            run(v, "echo danach", 1);
            Fx.run(() -> assertEquals("danach", v.outputOf(blocks(v).get(0)).strip()));
            if (p.kind() == Kind.CMD) return; // kennt keine mehrzeiligen Befehle
            boolean fish = p.name().startsWith("fish"); // fish hat eigene Schleifen: for ... end
            String lines = fish ? "for i in 1 2\necho \"zahl\\$i;$i\"\nend"
                    : p.kind() != Kind.POWERSHELL && p.kind() != Kind.CMD ? "for i in 1 2; do\necho \"zahl\\$i;$i\"\ndone" : "foreach ($i in 1,2) {\necho ('zahl\\' + $i + ';' + $i)\n}";
            run(v, lines, 2);
            String whole = blocks(v).get(1).command();
            assertTrue(whole.contains("zahl\\") && whole.endsWith(fish ? "end" : p.kind() != Kind.POWERSHELL && p.kind() != Kind.CMD ? "done" : "}"), "ganzer Befehl: " + whole);
            run(v, whole, 3);
            Fx.run(() -> {
                String out = v.outputOf(blocks(v).get(2));
                String word = p.kind() != Kind.POWERSHELL && p.kind() != Kind.CMD ? "zahl$i;" : "zahl\\"; // Bash liest \$ als Dollarzeichen
                assertTrue(out.contains(word + "1") && out.contains(word + "2"), "wiederholt: " + out);
            });
        } finally {
            Fx.run(() -> {
                v.session().close();
                stage.close();
            });
        }
    }
}
