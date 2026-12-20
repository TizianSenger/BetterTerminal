package dev.gimbal.lsp;

import dev.gimbal.Fx;
import dev.gimbal.core.Activity;
import dev.gimbal.core.SettingsStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Ein Sprachserver, der abstuerzt, startet von selbst neu; stuerzt er immer wieder ab, gibt Gimbal auf. */
class CrashRestartTest {
    @TempDir
    Path dir;

    @Test
    void crashedServerStartsAgainUntilItKeepsCrashing() throws Exception {
        Fx.start();
        Path file = Files.writeString(dir.resolve("probe.crash"), "x");
        // Ein "Server", der sofort endet: so sieht fuer Gimbal ein Absturz aus
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Activity activity = new Activity();
        LspService service = Fx.get(() -> {
            LspService s = new LspService(new SettingsStore(dir.resolve("settings.json")), dir.resolve("lsp"));
            s.register(ServerSpec.of("crash", "Crashy", Set.of("crash"), root -> Optional.of(List.of(java.toString(), "-version"))));
            s.setActivity(activity);
            s.trust(dir);
            return s;
        });
        try {
            int[] started = {0};
            LspSession[] last = {null};
            // Wie ein Editor: nach jeder Aenderung wieder nachfragen
            Fx.await("aufgegeben", 60, () -> {
                LspService.Support now = service.supportFor(file, "crash");
                if (now.session() != null && now.session() != last[0]) {
                    last[0] = now.session();
                    started[0]++;
                }
                return last[0] != null && last[0].state() == LspSession.State.FAILED
                        && activity.recent().stream().anyMatch(e -> e.text().contains("keeps crashing"));
            });
            assertEquals(LspService.MAX_CRASHES + 1, started[0], "erster Start und drei Neustarts");
            assertTrue(Fx.get(() -> activity.recent().stream().filter(e -> e.text().contains("restarting it")).count()) >= LspService.MAX_CRASHES);
            // Aufgegeben: Die Sitzung bleibt stehen, damit der Editor "Restart" anbietet
            assertSame(last[0], Fx.get(() -> service.supportFor(file, "crash").session()));
            Fx.run(service::restart);
            assertTrue(Fx.get(() -> activity.recent().get(0).text().startsWith("Restarted")));
        } finally {
            Fx.run(service::shutdown);
        }
    }
}
