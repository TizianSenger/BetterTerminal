package dev.gimbal.terminal;

import dev.gimbal.Fx;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.WritableImage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Rahmen, Bloecke und Powerline-Zeichen zeichnet das Terminal selbst, damit sie lueckenlos aneinanderstossen. */
class GlyphPainterTest {
    @Test
    void everyDrawnCharacterLeavesInk() throws Exception {
        int drawn = Fx.get(() -> {
            Canvas canvas = new Canvas(20, 40);
            GraphicsContext g = canvas.getGraphicsContext2D();
            int count = 0;
            for (char c = 0x2500; c <= 0x25FF; c++) count += paint(canvas, g, c);
            for (char c = 0xE0B0; c <= 0xE0BF; c++) count += paint(canvas, g, c);
            assertFalse(GlyphPainter.handles('a'));
            return count;
        });
        assertTrue(drawn > 150, "gezeichnete Zeichen: " + drawn);
    }

    private static int paint(Canvas canvas, GraphicsContext g, char c) {
        if (!GlyphPainter.handles(c)) return 0;
        g.clearRect(0, 0, 20, 40);
        g.setFill(javafx.scene.paint.Color.WHITE);
        g.setStroke(javafx.scene.paint.Color.WHITE);
        GlyphPainter.paint(g, c, 0, 0, 20, 40);
        WritableImage shot = canvas.snapshot(null, null);
        for (int y = 0; y < 40; y++) {
            for (int x = 0; x < 20; x++) if (shot.getPixelReader().getColor(x, y).getBrightness() > 0.2) return 1;
        }
        throw new AssertionError("nichts gezeichnet fuer U+" + Integer.toHexString(c));
    }
}
