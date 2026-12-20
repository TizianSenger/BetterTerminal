package dev.gimbal.viewer;

import dev.gimbal.core.Texts;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.image.Image;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Ein geoeffnetes PDF. PDFBox ist nicht fuer mehrere Threads gedacht, deshalb laeuft alles nacheinander auf
 * einem eigenen Thread. Massangaben in Punkt (1/72 Zoll) mit Ursprung oben links.
 */
final class PdfDocument {
    /** Ueber 25 Megapixel je Seite wird nicht schaerfer gezeichnet, sonst reicht der Speicher nicht. */
    private static final double MAX_PIXELS = 25_000_000;
    private static final int MAX_HITS = 2000;

    static final class PasswordRequired extends IOException {
        private static final long serialVersionUID = 1L;

        PasswordRequired(Throwable cause) {
            super("Password required", cause);
        }
    }

    record Size(double width, double height) {}

    record Box(double x, double y, double width, double height) {}

    record Hit(int page, List<Box> boxes) {}

    private final ExecutorService thread = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("gimbal-pdf").factory());
    private PDDocument document;
    private PDFRenderer renderer;

    private <T> CompletableFuture<T> run(Callable<T> work) {
        CompletableFuture<T> f = new CompletableFuture<>();
        if (thread.isShutdown()) {
            f.completeExceptionally(new IOException("Document is closed"));
            return f;
        }
        thread.execute(() -> {
            try {
                f.complete(work.call());
            } catch (Throwable t) { // kaputte PDFs loesen alles Moegliche aus, auch OutOfMemoryError
                f.completeExceptionally(t);
            }
        });
        return f;
    }

    /** @param password null = keines */
    CompletableFuture<List<Size>> open(Path file, String password) {
        return run(() -> {
            PDDocument loaded;
            try {
                // Ganz in den Speicher, damit die Datei nicht gesperrt ist, waehrend sie offen ist.
                loaded = Loader.loadPDF(Files.readAllBytes(file), password == null ? "" : password);
            } catch (InvalidPasswordException e) {
                throw new PasswordRequired(e);
            }
            // Erst die neue Fassung ganz laden, dann die alte schliessen: Ist die neue kaputt, bleibt die alte sichtbar
            if (document != null) document.close();
            document = loaded;
            renderer = new PDFRenderer(document);
            renderer.setSubsamplingAllowed(true);
            List<Size> sizes = new ArrayList<>();
            for (var page : document.getPages()) {
                PDRectangle r = page.getCropBox();
                boolean sideways = page.getRotation() % 180 != 0;
                sizes.add(sideways ? new Size(r.getHeight(), r.getWidth()) : new Size(r.getWidth(), r.getHeight()));
            }
            return sizes;
        });
    }

    CompletableFuture<Image> render(int page, double scale) {
        return run(() -> {
            PDRectangle r = document.getPage(page).getCropBox();
            double limit = Math.sqrt(MAX_PIXELS / Math.max(1, r.getWidth() * r.getHeight()));
            return SwingFXUtils.toFXImage(renderer.renderImage(page, (float) Math.min(scale, limit), ImageType.RGB), null);
        });
    }

    CompletableFuture<List<Hit>> search(String query) {
        return run(() -> {
            List<Hit> hits = new ArrayList<>();
            String q = Texts.lower(query);
            for (int page = 0; page < document.getNumberOfPages() && hits.size() < MAX_HITS; page++) {
                PageText text = new PageText();
                text.read(document, page);
                String all = Texts.lower(text.chars.toString());
                for (int at = all.indexOf(q); at >= 0; at = all.indexOf(q, at + q.length())) {
                    List<Box> boxes = text.boxes(at, Math.min(at + q.length(), text.positions.size()));
                    if (!boxes.isEmpty()) hits.add(new Hit(page, boxes));
                }
            }
            return hits;
        });
    }

    /** Text einer Seite, bei dem zu jedem Zeichen die Stelle auf dem Blatt bekannt ist. */
    private static final class PageText extends PDFTextStripper {
        private final StringBuilder chars = new StringBuilder();
        private final List<TextPosition> positions = new ArrayList<>();

        PageText() {
            setSortByPosition(true);
        }

        void read(PDDocument document, int page) throws IOException {
            setStartPage(page + 1);
            setEndPage(page + 1);
            getText(document);
        }

        @Override
        protected void writeString(String text, List<TextPosition> textPositions) {
            for (TextPosition p : textPositions) add(p.getUnicode(), p);
        }

        /** Trennzeichen liegen nirgends auf dem Blatt. So findet die Suche auch Text ueber Wort- und Zeilengrenzen. */
        @Override
        protected void writeWordSeparator() {
            add(" ", null);
        }

        @Override
        protected void writeLineSeparator() {
            add(" ", null);
        }

        private void add(String s, TextPosition p) {
            for (int i = 0; s != null && i < s.length(); i++) {
                chars.append(s.charAt(i));
                positions.add(p);
            }
        }

        /** Ein Kasten je Zeile. */
        List<Box> boxes(int from, int to) {
            List<Box> result = new ArrayList<>();
            for (TextPosition p : positions.subList(from, to)) {
                if (p == null) continue;
                double h = p.getHeightDir() * 1.5;
                Box b = new Box(p.getXDirAdj(), p.getYDirAdj() - h * 0.85, p.getWidthDirAdj(), h);
                Box last = result.isEmpty() ? null : result.get(result.size() - 1);
                if (last != null && Math.abs(last.y - b.y) < last.height / 2) {
                    result.set(result.size() - 1, new Box(last.x, Math.min(last.y, b.y),
                            Math.max(last.width, b.x + b.width - last.x), Math.max(last.height, b.height)));
                } else {
                    result.add(b);
                }
            }
            return result;
        }
    }

    void close() {
        run(() -> {
            if (document != null) document.close();
            return null;
        });
        thread.shutdown();
    }
}
