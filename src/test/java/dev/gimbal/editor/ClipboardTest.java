package dev.gimbal.editor;

import dev.gimbal.Fx;
import dev.gimbal.ui.PlainCodeArea;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Kopieren und Einfuegen im selben Editor; mit dem Format von RichTextFX warf das unter Windows eine Ausnahme. */
class ClipboardTest {
    @Test
    void copyThenPasteInTheSameArea() throws Exception {
        Fx.start();
        Fx.run(() -> {
            PlainCodeArea a = new PlainCodeArea("hallo welt");
            a.selectRange(0, 5);
            a.copy();
            a.moveTo(a.getLength());
            a.paste();
            assertEquals("hallo welthallo", a.getText());
            a.selectRange(0, 6);
            a.cut();
            a.moveTo(a.getLength());
            a.paste();
            assertEquals("welthallohallo ", a.getText());
        });
    }
}
