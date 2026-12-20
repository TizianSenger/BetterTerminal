package dev.gimbal.lsp;

import java.util.Locale;
import dev.gimbal.Fx;
import dev.gimbal.LanguageCase;
import dev.gimbal.core.SettingsStore;
import org.eclipse.lsp4j.Position;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Startet jeden Sprachserver wirklich: Findet er einen Fehler, und schlaegt er das Richtige vor? */
class LanguageServerTest {
    @TempDir(cleanup = CleanupMode.NEVER) // manche Server halten den Ordner noch kurz offen
    Path dir;
    @TempDir(cleanup = CleanupMode.NEVER) // getrennt: Der Java-Server verweigert Projekte, in denen seine eigenen Daten liegen
    Path profile;
    private LspService service;
    private SettingsStore settings;

    @BeforeEach
    void start() throws Exception {
        service = Fx.get(() -> {
            settings = new SettingsStore(profile.resolve("settings.json"));
            settings.update(s -> s.lsp.trusted.add(dir.toString()));
            return new LspService(settings, profile.resolve("lsp"));
        });
    }

    @AfterEach
    void stop() throws Exception {
        Fx.run(service::shutdown);
    }

    /** Startbefehl und Projektordner sucht der Dienst im Hintergrund; bis dahin heisst es PREPARING. */
    private LspService.Support support(Path file, String language) throws Exception {
        Fx.await("vorbereitet", 30, () -> service.supportFor(file, language).need() != LspService.Need.PREPARING);
        return Fx.get(() -> service.supportFor(file, language));
    }

    @Test
    void switchingOffEndsRunningServers() throws Exception {
        LanguageCase json = LanguageCase.all().filter(c -> "json".equals(c.language())).findFirst().orElseThrow();
        json.assumeInstalled(service, dir);
        Path file = json.write(dir);
        LspSession session = support(file, "json").session();
        Fx.await("bereit", 60, () -> session.state() == LspSession.State.READY);
        Fx.run(() -> {
            service.stopIfIdle(session);
            assertEquals(1, service.sessions().size(), "eben erst gestartet, also noch nicht untaetig");
            settings.update(s -> s.lsp.enabled = false);
            assertTrue(service.sessions().isEmpty());
        });
        Fx.await("Prozess weg", 15, session::ended);
    }

    @Test
    void everyServerLanguageHasACase() {
        Set<String> tested = LanguageCase.all().map(LanguageCase::language).collect(Collectors.toCollection(TreeSet::new));
        Set<String> offered = service.specs().stream().flatMap(s -> s.languages().stream()).collect(Collectors.toCollection(TreeSet::new));
        assertEquals(offered, tested);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("dev.gimbal.LanguageCase#all")
    void findsErrorsAndCompletes(LanguageCase c) throws Exception {
        c.assumeInstalled(service, dir);
        Path file = c.write(dir);
        LspService.Support prepared = support(file, c.language());
        LspSession session = Fx.get(() -> {
            LspService.Support s = prepared;
            assertEquals(LspService.Need.RUNNING, s.need());
            s.session().open(file, LspService.protocolId(c.language(), file), c.text());
            return s.session();
        });
        Fx.await("Server bereit, ist: " + session.message(), 90, () -> session.state() == LspSession.State.READY);

        if (c.error() != null) {
            Fx.await("Meldung „" + c.error() + "“", 60, () -> service.diagnostics().getOrDefault(file, List.of()).stream()
                    .anyMatch(d -> d.getMessage().getLeft().toLowerCase(Locale.ROOT).contains(c.error())));
        }
        if (c.completion() == null) return;
        Position[] places = {TextEdits.position(c.text(), c.caret()), TextEdits.position(c.text(), c.wordStart())};
        List<String> labels = List.of();
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        for (int i = 0; labels.stream().noneMatch(l -> l.contains(c.completion())) && System.nanoTime() < end; i++) { // Analyse laeuft evtl. noch
            labels = session.complete(file, places[i % 2], null).get(20, TimeUnit.SECONDS).getItems().stream().map(x -> x.getLabel()).toList();
            Thread.sleep(200);
        }
        List<String> found = labels;
        assertTrue(found.stream().anyMatch(l -> l.contains(c.completion())),
                () -> c.completion() + " fehlt in " + found.stream().limit(30).toList());
    }
}
