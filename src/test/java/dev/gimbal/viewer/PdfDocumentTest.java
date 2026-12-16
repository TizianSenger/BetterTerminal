package dev.gimbal.viewer;

import dev.gimbal.Fx;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.*;

class PdfDocumentTest {
    @TempDir
    Path dir;

    @BeforeAll
    static void toolkit() {
        Fx.start();
    }

    private Path write(String password) throws IOException {
        Path f = dir.resolve("test.pdf");
        try (PDDocument d = new PDDocument()) {
            for (String text : new String[]{"Hallo Welt", "Seite zwei mit Welt und Welt"}) {
                PDPage p = new PDPage(PDRectangle.A4);
                d.addPage(p);
                try (PDPageContentStream c = new PDPageContentStream(d, p)) {
                    c.beginText();
                    c.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 20);
                    c.newLineAtOffset(100, 700);
                    c.showText(text);
                    c.endText();
                }
            }
            d.getPage(1).setRotation(90);
            if (password != null) d.protect(new StandardProtectionPolicy("chef", password, new AccessPermission()));
            d.save(f.toFile());
        }
        return f;
    }

    @Test
    void opensRendersAndSearches() throws Exception {
        Path f = write(null);
        PdfDocument pdf = new PdfDocument();
        List<PdfDocument.Size> sizes = pdf.open(f, null).get();
        assertEquals(2, sizes.size());
        assertTrue(sizes.get(0).height() > sizes.get(0).width());
        assertTrue(sizes.get(1).width() > sizes.get(1).height(), "gedrehte Seite liegt quer");

        var image = pdf.render(0, 2).get();
        assertEquals(sizes.get(0).width() * 2, image.getWidth(), 2);

        List<PdfDocument.Hit> hits = pdf.search("welt").get();
        assertEquals(List.of(0, 1, 1), hits.stream().map(PdfDocument.Hit::page).toList());
        PdfDocument.Box b = hits.get(0).boxes().get(0);
        assertTrue(b.x() > 140 && b.x() < 170 && b.y() > 115 && b.y() < 145, "Treffer liegt auf dem Wort: " + b);
        assertTrue(pdf.search("gibtsnicht").get().isEmpty());

        pdf.close();
        Files.delete(f); // die Datei darf nicht gesperrt sein
        assertThrows(ExecutionException.class, () -> pdf.render(0, 1).get());
    }

    @Test
    void asksForPassword() throws Exception {
        Path f = write("geheim");
        PdfDocument pdf = new PdfDocument();
        ExecutionException e = assertThrows(ExecutionException.class, () -> pdf.open(f, null).get());
        assertInstanceOf(PdfDocument.PasswordRequired.class, e.getCause());
        assertEquals(2, pdf.open(f, "geheim").get().size());
        pdf.close();
    }
}
