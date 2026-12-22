package dev.gimbal.terminal;

import com.jediterm.core.util.TermSize;
import com.jediterm.terminal.CursorShape;
import com.jediterm.terminal.TerminalDisplay;
import com.jediterm.terminal.emulator.mouse.MouseFormat;
import com.jediterm.terminal.emulator.mouse.MouseMode;
import com.jediterm.terminal.model.TerminalSelection;
import dev.gimbal.terminal.ShellProfile.Kind;
import javafx.application.Platform;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class TerminalTest {
    @BeforeAll
    static void startToolkit() {
        prompt.start();
        dev.gimbal.Fx.start();
    }

    private static ShellProfile profile(Kind kind) {
        return new ShellProfile("x", "X", "", kind, List.of("x"), Map.of());
    }

    @Test
    void quotesPathsPerShell() {
        assertEquals("'C:\\it''s'", profile(Kind.POWERSHELL).quote("C:\\it's"));
        assertEquals("'C:\\a\u2019\u2019; calc'", profile(Kind.POWERSHELL).quote("C:\\a\u2019; calc"));
        assertEquals("'C:/it'\\''s'", profile(Kind.BASH).quote("C:\\it's"));
        assertEquals("'/mnt/c/it'\\''s'", profile(Kind.WSL).quote("C:\\it's"));
        assertEquals("'/home/ada/x y'", profile(Kind.WSL).quote("\\\\wsl.localhost\\Ubuntu\\home\\ada\\x y"));
        assertEquals("cd '/mnt/d/'", profile(Kind.WSL).cdCommand(Path.of("D:\\")));
        assertEquals("'/'", profile(Kind.WSL).quote("\\\\wsl$\\Ubuntu\\"));
        assertEquals(List.of("x", "--cd", "/home/ada"), profile(Kind.WSL).commandIn(Path.of("\\\\wsl.localhost\\Ubuntu\\home\\ada")));
        assertEquals(List.of("x"), profile(Kind.WSL).commandIn(Path.of("C:\\Users")));
        assertFalse(dev.gimbal.core.PathUtil.otherComputer(Path.of("\\\\wsl.localhost\\Ubuntu\\home"), Path.of("C:\\")));
        assertTrue(dev.gimbal.core.PathUtil.otherComputer(Path.of("\\\\fremd\\x\\y"), Path.of("C:\\")));
        assertEquals("\"C:\\a & b\"", profile(Kind.CMD).quote("C:\\a & b"));
        assertEquals("C:\\a\\b.txt", profile(Kind.CMD).quoteIfNeeded("C:\\a\\b.txt"));
        assertEquals("'C:\\$x'", profile(Kind.POWERSHELL).quoteIfNeeded("C:\\$x"));
    }

    @Test
    void pastedTextCannotLeavePasteMode() {
        assertEquals("a[201~b\rc", TerminalView.sanitizePaste("a\u001b[201~b\r\nc"));
        assertEquals("tab\tok äöü", TerminalView.sanitizePaste("tab\tok äöü"));
    }

    /** Eine Zeile von einer Webseite, mit Umbruch am Ende: Sie darf nicht schon beim Einfuegen loslaufen. */
    @Test
    void aSinglePastedLineDoesNotRunByItself() {
        assertEquals("npm install foo", TerminalView.pasted("npm install foo\r\n"));
        assertEquals("ls", TerminalView.pasted("ls  \n\n"));
        assertEquals("a\rb\r", TerminalView.pasted("a\nb\n"), "mehrere Zeilen bleiben, wie sie sind; dafuer gibt es die Rueckfrage");
    }

    @Test
    void encodesKeys() {
        assertArrayEquals(new byte[]{3}, KeyEncoder.encode(KeyCode.C, true, false, false));
        assertArrayEquals(new byte[]{27, 'b'}, KeyEncoder.encode(KeyCode.B, false, true, false));
        assertNull(KeyEncoder.encode(KeyCode.Q, false, false, false));
    }

    @TestFactory
    Stream<DynamicTest> realShellsReportFolderAndExitCode(@TempDir Path dir) throws Exception {
        Path target = Files.createDirectory(dir.resolve("ä b; c's"));
        ShellRegistry shells = new ShellRegistry();
        shells.detect(Path.of(System.getProperty("java.io.tmpdir"), "gimbal-shell-test"));
        Files.createDirectory(dir.resolve(".git")); // in WSL fragt der Prompt nur in Repositorys
        return Stream.concat(shells.all().stream().filter(ShellProfile::integrated), LinuxShells.of(shells.all()))
                .map(p -> DynamicTest.dynamicTest(p.name(), () -> drive(p, dir.toRealPath(), target.toRealPath())));
    }

    @TestFactory
    Stream<DynamicTest> longPathsKeepThePromptOnOneLine(@TempDir Path dir) throws Exception {
        Path deep = Files.createDirectories(dir.resolve("ein-ziemlich-langer-ordner/noch-ein-ziemlich-langer-ordner/ziel"));
        ShellRegistry shells = new ShellRegistry();
        shells.detect(Path.of(System.getProperty("java.io.tmpdir"), "gimbal-shell-test"));
        return shells.all().stream().filter(p -> p.kind() == Kind.POWERSHELL || p.kind() == Kind.BASH)
                .map(p -> DynamicTest.dynamicTest(p.name(), () -> {
                    TerminalSession s = onFx(() -> new TerminalSession(p, prompt.environment(), deep.toRealPath(), new TermSize(80, 30), 500, new NoDisplay()));
                    onFx(() -> {
                        s.start(c -> { });
                        return null;
                    });
                    await(() -> screen(s).contains("(GIMBALGIT)"), "Prompt");
                    String line = screen(s).lines().filter(l -> l.contains("ziel")).findFirst().orElseThrow(() -> new AssertionError(screen(s)));
                    assertTrue(line.contains("(GIMBALGIT)"), "Pfad und Git-Infos in einer Zeile: " + screen(s));
                    assertTrue(line.contains(p.kind() == Kind.BASH ? "..." : "\u2026\\"), line);
                    onFx(() -> {
                        s.close();
                        return null;
                    });
                }));
    }

    /** Was der Prompt-Server zuletzt gefragt wurde. */
    private static volatile String asked = "";
    private static final PromptServer prompt = new PromptServer((dir, branchShown, status) -> {
        asked = dir + "|" + branchShown;
        return "(GIMBALGIT)";
    });

    /** In WSL fragt die Shell Git selbst und schickt die Antwort mit. */
    @Test
    void takesTheAnswerOfGitFromLinux() throws Exception {
        String git = "# branch.oid abc\0# branch.head main\0? neu.txt\0? abgeschn";
        String known = java.util.Base64.getEncoder().encodeToString(git.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("[# branch.oid abc|# branch.head main|? neu.txt|]", ask("\t" + known), "Angefangenes faellt weg");
        assertEquals("[]", ask(""), "ohne Antwort");
        assertEquals("[]", ask("\tkein Base64!"));
    }

    private static String ask(String more) throws Exception {
        PromptServer server = new PromptServer((dir, branchShown, status) -> "[" + status.replace('\0', '|') + "]");
        server.start();
        try (java.net.Socket s = new java.net.Socket("127.0.0.1", Integer.parseInt(server.environment().get("GIMBAL_PROMPT_PORT")))) {
            s.getOutputStream().write((server.environment().get("GIMBAL_PROMPT_TOKEN") + "\t0\tC:/x" + more + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return new String(s.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).strip();
        } finally {
            server.stop();
        }
    }

    @Test
    void installsScriptsLinuxCanRead(@TempDir Path dir) throws Exception {
        ShellFolder folder = ShellFolder.install(dir);
        try (Stream<Path> files = Files.walk(dir)) {
            List<Path> all = files.filter(Files::isRegularFile).toList();
            assertEquals(4, all.size());
            for (Path f : all) assertFalse(Files.readString(f).contains("\r"), f.toString());
        }
        assertTrue(Files.exists(dir.resolve("share/fish/vendor_conf.d/gimbal.fish")));
        var wsl = folder.wsl("EIGENE/p");
        assertTrue(wsl.get("WSLENV").startsWith("EIGENE/p:PROMPT_COMMAND/u:") && wsl.get("ZDOTDIR").endsWith("/zsh"));
        assertTrue(wsl.get("XDG_DATA_DIRS").endsWith("/share:/usr/local/share:/usr/share"));
        var zsh = folder.unix("/usr/bin/zsh", java.util.Map.of("ZDOTDIR", "/home/x/z", "XDG_DATA_DIRS", "/eigene"));
        assertEquals("/home/x/z", zsh.get("GIMBAL_ZDOTDIR"));
        assertTrue(zsh.get("XDG_DATA_DIRS").endsWith("/share:/eigene"));
        assertEquals(java.util.Map.of(), folder.unix("/bin/sh", java.util.Map.of()));
    }

    private static String screen(TerminalSession s) {
        return s.buffer().getScreenLines();
    }

    private void drive(ShellProfile p, Path start, Path target) throws Exception {
        TerminalSession s = onFx(() -> new TerminalSession(p, prompt.environment(), start, new TermSize(120, 30), 500, new NoDisplay()));
        CompletableFuture<Integer> exit = new CompletableFuture<>();
        CompletableFuture<TerminalSession.CommandResult> cd = new CompletableFuture<>();
        onFx(() -> {
            s.start(exit::complete);
            return null;
        });
        await(s::isAtPrompt, "erster Prompt");
        assertEquals(start, s.cwdProperty().get());

        if (p.kind() != Kind.CMD) { // cmd kann nicht fragen
            await(() -> screen(s).contains("(GIMBALGIT)"), "Git-Infos im Prompt:\n" + screen(s));
            // Bash und der Standard-Prompt von fish zeigen den Branch schon selbst
            assertEquals(start + "|" + (p.kind() == Kind.BASH || p.name().startsWith("fish")), Path.of(asked.split("\\|")[0]) + "|" + asked.split("\\|")[1]);
        }
        s.setOnCommandFinished(cd::complete);
        assertTrue(onFx(() -> s.changeDirectory(target)));
        await(() -> target.equals(s.cwdProperty().get()), "Ordnerwechsel, ist " + s.cwdProperty().get());
        assertEquals(0, cd.get(5, TimeUnit.SECONDS).exitCode());

        if (p.kind() != Kind.CMD) { // cmd kennt im Prompt keinen Exit-Code
            CompletableFuture<TerminalSession.CommandResult> failed = new CompletableFuture<>();
            s.setOnCommandFinished(failed::complete);
            String fail = switch (p.kind()) {
                case WSL -> "sh -c 'exit 7'";
                case BASH -> "cmd.exe //c exit 7";
                default -> "cmd.exe /c exit 7";
            };
            onFx(() -> s.runCommand(fail));
            assertEquals(7, failed.get(15, TimeUnit.SECONDS).exitCode());
        }
        onFx(() -> {
            s.send("exit\r");
            return null;
        });
        assertNotNull(exit.get(15, TimeUnit.SECONDS));
        onFx(() -> {
            s.close();
            return null;
        });
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> work) throws Exception {
        CompletableFuture<T> f = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                f.complete(work.call());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        return f.get(20, TimeUnit.SECONDS);
    }

    private static void await(BooleanSupplier condition, String what) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < end, "Zeitüberschreitung: " + what);
            Thread.sleep(50);
        }
    }

    private static final class NoDisplay implements TerminalDisplay {
        public void setCursor(int x, int y) {}
        public void setCursorShape(CursorShape s) {}
        public void beep() {}
        public void scrollArea(int top, int size, int dy) {}
        public void setCursorVisible(boolean v) {}
        public void useAlternateScreenBuffer(boolean u) {}
        public String getWindowTitle() { return ""; }
        public void setWindowTitle(String t) {}
        public TerminalSelection getSelection() { return null; }
        public void terminalMouseModeSet(MouseMode m) {}
        public void setMouseFormat(MouseFormat f) {}
        public boolean ambiguousCharsAreDoubleWidth() { return false; }
    }
}
