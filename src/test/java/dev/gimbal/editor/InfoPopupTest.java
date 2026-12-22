package dev.gimbal.editor;

import dev.gimbal.Fx;
import javafx.geometry.Point2D;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.eclipse.lsp4j.Hover;
import org.eclipse.lsp4j.MarkedString;
import org.eclipse.lsp4j.MarkupContent;
import org.eclipse.lsp4j.jsonrpc.messages.Either;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Der Hinweis im Editor: Text aus jeder Form, die Sprachserver liefern, Markdown ohne Zeichen, Meldungen mit "Beheben". */
class InfoPopupTest {
    @Test
    void readsEveryKindOfHover() {
        assertEquals("", InfoPopup.text(null));
        assertEquals("**fett**", InfoPopup.text(new Hover(new MarkupContent("markdown", "**fett**"))));
        Hover old = new Hover(List.of(Either.forLeft("Erklaerung"), Either.forRight(new MarkedString("java", "int x"))));
        assertEquals("Erklaerung\n\n```\nint x\n```", InfoPopup.text(old));
    }

    @Test
    void markdownBecomesPlainText() {
        assertEquals("Hilfe und Bild", InfoPopup.plain("[Hilfe](https://x) und ![Bild](b.png)"));
        assertEquals("• eins\n• zwei", InfoPopup.plain("* eins\n- zwei"));
        assertEquals("Titel\nfett code", InfoPopup.plain("## Titel\n**fett** `code`"));
        assertEquals("a < b > c & [x] d", InfoPopup.plain("a &lt; b &gt; c &amp; \\[x\\]&nbsp;d"));
        assertEquals("a\n\nb", InfoPopup.plain("a\n\n\n\nb"));
    }

    @Test
    void showsProblemsDocumentationAndFix() throws Exception {
        Fx.start();
        AtomicInteger fixed = new AtomicInteger();
        Fx.run(() -> {
            StackPane owner = new StackPane();
            Stage stage = new Stage();
            stage.setScene(new Scene(owner, 200, 100));
            stage.show();
            InfoPopup p = new InfoPopup();
            String longDoc = "Text vorher\n```java\nint x = 1;\n```\nund nachher " + "lang ".repeat(800);
            p.show(owner, new Point2D(100, 100), List.of("Fehler eins", "Fehler zwei"), longDoc, fixed::incrementAndGet);
            assertTrue(p.isShowing());
            var root = javafx.stage.Window.getWindows().stream().filter(w -> w instanceof javafx.stage.Popup && w.isShowing())
                    .map(w -> ((javafx.stage.Popup) w).getContent().get(0)).findFirst().orElseThrow();
            List<String> texts = root.lookupAll(".label").stream().map(n -> ((Label) n).getText()).toList();
            assertTrue(texts.contains("Fehler eins") && texts.contains("int x = 1;"), texts.toString());
            assertTrue(texts.stream().anyMatch(t -> t.endsWith("…")), "lange Beschreibung gekuerzt");
            ((Hyperlink) root.lookup(".hyperlink")).fire();
            p.hideSoon();
            p.show(owner, new Point2D(100, 100), List.of(), "", null);
            p.hide();
            assertFalse(p.isShowing());
            stage.hide();
        });
        assertEquals(1, fixed.get());
    }
}
