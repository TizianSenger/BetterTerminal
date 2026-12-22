package dev.gimbal;

import dev.gimbal.viewer.PdfTab;
import javafx.scene.Node;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Der PDF-Betrachter mit Tastatur, Seitenfeld, Zoom mit Strg+Rad, Suche und einem PDF mit Passwort. */
class PdfViewerTest {
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path dir;
    private static TestApp app;

    @BeforeAll
    static void start() throws Exception {
        app = TestApp.start(dir, "{\"version\":6}");
    }

    @AfterAll
    static void stop() throws Exception {
        app.close();
    }

    /** Ein PDF mit Text auf jeder Seite; mit Passwort, wenn eins angegeben ist. */
    private static Path pdf(String name, int pages, String password) throws Exception {
        Path f = dir.resolve(name);
        try (PDDocument d = new PDDocument()) {
            for (int i = 0; i < pages; i++) {
                PDPage p = new PDPage();
                d.addPage(p);
                try (PDPageContentStream c = new PDPageContentStream(d, p)) {
                    c.beginText();
                    c.setFont(new PDType1Font(FontName.HELVETICA), 18);
                    c.newLineAtOffset(72, 700);
                    c.showText("Seite " + (i + 1) + " Apfel" + (i % 2 == 0 ? " Birne" : ""));
                    c.endText();
                }
            }
            if (password != null) {
                StandardProtectionPolicy policy = new StandardProtectionPolicy("eigner", password, new AccessPermission());
                policy.setEncryptionKeyLength(128);
                d.protect(policy);
            }
            d.save(f.toFile());
        }
        return f;
    }

    private static PdfTab tab() {
        return (PdfTab) app.active();
    }

    private static void key(KeyCode code, boolean ctrl) throws Exception {
        Fx.run(() -> {
            Node scroll = tab().content().lookup(".pdf-scroll");
            scroll.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, ctrl, false, false));
        });
    }

    private static TextField field(int index) throws Exception {
        return Fx.get(() -> (TextField) tab().content().lookupAll(".viewer-bar .text-field").toArray()[index]);
    }

    @Test
    void pagesKeysZoomAndSearch() throws Exception {
        Path f = pdf("zwoelf.pdf", 12, null);
        Fx.run(() -> app.window.openFile(f));
        Fx.await("gezeichnet", 20, () -> app.active() instanceof PdfTab p && p.status().startsWith("12 pages") && !p.status().contains(" 0 rendered"));
        TextField page = field(0);

        // Tasten: weiter, zurueck, Ende, Anfang
        for (KeyCode k : new KeyCode[]{KeyCode.PAGE_DOWN, KeyCode.RIGHT, KeyCode.PAGE_UP, KeyCode.LEFT, KeyCode.END}) key(k, false);
        Fx.await("am Ende", 10, () -> "12".equals(page.getText()));
        key(KeyCode.HOME, false);
        Fx.await("am Anfang", 10, () -> "1".equals(page.getText()));
        key(KeyCode.A, false); // nichts

        // Seitenfeld: eine Zahl springt, Unsinn stellt die Nummer wieder her
        Fx.run(() -> {
            page.setText("7");
            page.fireEvent(new javafx.event.ActionEvent());
        });
        Fx.await("Seite 7", 10, () -> "7".equals(page.getText()));
        Fx.run(() -> {
            page.setText("sieben");
            page.fireEvent(new javafx.event.ActionEvent());
        });
        Fx.await("wieder eine Zahl", 10, () -> page.getText().matches("\\d+"));

        // Zoom: Strg+Rad, Strg+Plus und Minus, ohne Strg scrollt es nur
        String before = Fx.get(() -> TestApp.text(tab().content().lookup(".viewer-bar")));
        Fx.run(() -> {
            Node scroll = tab().content().lookup(".pdf-scroll");
            for (double delta : new double[]{40, 40, -40, 0}) {
                scroll.fireEvent(new ScrollEvent(ScrollEvent.SCROLL, 10, 10, 10, 10, false, true, false, false, false, false,
                        0, delta, 0, delta, ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
            }
            scroll.fireEvent(new ScrollEvent(ScrollEvent.SCROLL, 10, 10, 10, 10, false, false, false, false, false, false,
                    0, -40, 0, -40, ScrollEvent.HorizontalTextScrollUnits.NONE, 0, ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
        });
        Fx.await("gezoomt", 5, () -> !TestApp.text(tab().content().lookup(".viewer-bar")).equals(before));
        key(KeyCode.PLUS, true);
        key(KeyCode.MINUS, true);
        key(KeyCode.F, true); // springt ins Suchfeld

        // Suche: Treffer, weiter mit Enter, zurueck mit Umschalt+Enter, nichts gefunden, leer
        TextField search = field(1);
        Fx.run(() -> tab().search("Birne"));
        Fx.await("Treffer", 20, () -> tab().status().contains("6"));
        Fx.run(() -> {
            search.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            search.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, true, false, false, false));
        });
        Fx.run(() -> tab().search("Kirsche"));
        Fx.await("nichts", 20, () -> tab().status().toLowerCase().contains("no"));
        Fx.run(() -> tab().search(""));
        Fx.await("leer", 10, () -> tab().status().endsWith("search: "));
        app.reset();
        TestApp.assertNoErrors();
    }

    @Test
    void asksForThePassword() throws Exception {
        Path f = pdf("geheim.pdf", 2, "sesam");
        Fx.run(() -> app.window.openFile(f));
        Fx.await("geschuetzt: " + Fx.get(() -> app.active() == null ? "-" : TestApp.text(app.active().content())), 20,
                () -> app.active() instanceof PdfTab && TestApp.text(app.active().content()).contains("password protected"));
        app.answerNext("falsch", true);
        app.answerNext("sesam", true);
        Fx.await("offen", 20, () -> app.active() instanceof PdfTab p && p.status().startsWith("2 pages"));
        app.reset();
        TestApp.assertNoErrors();
    }
}
