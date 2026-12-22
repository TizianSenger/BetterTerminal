package dev.gimbal.media;

import dev.gimbal.media.ImageEdit.Step;
import dev.gimbal.media.ImageOps.Box;
import dev.gimbal.media.ImageOps.Mark;
import dev.gimbal.media.ImageOps.Shape;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Schritte, Rueckgaengig und Markierungen, ohne Oberflaeche. */
class ImageEditTest {
    private final ImageEdit edit = new ImageEdit(new BufferedImage(100, 50, BufferedImage.TYPE_INT_RGB));

    private static Step crop(int w, int h) {
        return Step.reshape(img -> ImageOps.crop(img, new Box(0, 0, w, h)));
    }

    private static Mark mark(Shape shape, String text, double... xy) {
        List<double[]> points = new java.util.ArrayList<>();
        for (int i = 0; i < xy.length; i += 2) points.add(new double[]{xy[i], xy[i + 1]});
        return new Mark(shape, points, 0xFFFF0000, 4, text);
    }

    @Test
    void undoesAndRedoesWithoutLimit() {
        for (int i = 1; i <= 60; i++) edit.add(crop(100 - i, 50));
        assertEquals(40, edit.render().getWidth());
        for (int i = 0; i < 60; i++) edit.undo();
        assertFalse(edit.canUndo());
        edit.undo(); // am Anfang: nichts
        assertEquals(100, edit.render().getWidth());
        assertFalse(edit.modified());
        edit.redo();
        assertEquals(99, edit.render().getWidth());
        edit.add(crop(10, 10));
        assertFalse(edit.canRedo(), "etwas Neues verwirft, was rueckgaengig gemacht war");
        edit.redo();
        assertEquals(10, edit.render().getWidth());
        assertEquals(100, edit.original().getWidth(), "das Original bleibt");
    }

    @Test
    void computesOnlyWhatIsNew() {
        AtomicInteger slow = new AtomicInteger();
        edit.add(Step.paint(img -> {
            slow.incrementAndGet();
            return img;
        }));
        Step slider = crop(90, 50);
        edit.add(slider);
        edit.render();
        for (int w = 80; w > 60; w--) {
            Step next = crop(w, 50);
            edit.amend(slider, next);
            slider = next;
            assertEquals(w, edit.render().getWidth());
        }
        assertEquals(1, slow.get(), "der Schritt davor wird beim Ziehen am Regler nicht neu berechnet");
        edit.undo();
        edit.render();
        assertEquals(1, slow.get());
        edit.redo();
        assertEquals(61, edit.render().getWidth(), "einmal ziehen ist einmal rueckgaengig");
        edit.amend(crop(1, 1), crop(2, 2));
        assertEquals(61, edit.render().getWidth(), "nur der letzte Schritt laesst sich nachstellen");
    }

    @Test
    void knowsWhatIsSaved() {
        edit.add(crop(50, 50));
        List<Step> written = edit.steps();
        edit.add(crop(40, 40));
        edit.saved(written);
        assertTrue(edit.modified(), "seit dem Speichern ging es weiter");
        edit.undo();
        assertFalse(edit.modified());
        edit.undo();
        assertTrue(edit.modified(), "auch weniger als gespeichert ist anders");
    }

    @Test
    void findsMovesAndDeletesMarks() {
        edit.add(Step.mark(mark(Shape.RECT, null, 10, 10, 30, 30)));
        edit.add(Step.mark(mark(Shape.LINE, null, 0, 40, 90, 40)));
        assertNull(edit.markAt(60, 20, 2));
        assertEquals(Shape.LINE, edit.markAt(50, 42, 2).mark().shape());
        Step rect = edit.markAt(20, 20, 2);
        assertEquals(Shape.RECT, rect.mark().shape());

        Step moved = Step.mark(ImageEdit.moved(rect.mark(), 40, 0));
        edit.replace(rect, moved);
        assertNull(edit.markAt(20, 20, 2));
        assertSame(moved, edit.markAt(60, 20, 2));
        assertEquals(0xFFFF0000, edit.render().getRGB(50, 20), "am neuen Platz gezeichnet");
        edit.remove(moved);
        assertNull(edit.markAt(60, 20, 2));
        edit.replace(moved, rect);
        edit.remove(moved);
        assertEquals(1, edit.steps().size(), "was nicht da ist, aendert nichts");
        edit.undo();
        assertSame(moved, edit.markAt(60, 20, 2), "geloescht laesst sich zurueckholen");

        edit.add(crop(80, 50));
        assertNull(edit.markAt(60, 20, 2), "nach dem Zuschneiden stimmen die Koordinaten nicht mehr");
    }

    @Test
    void everyShapeCanBeHit() {
        assertHit(mark(Shape.ARROW, null, 10, 10, 50, 10), 30, 12);
        assertHit(mark(Shape.PEN, null, 10, 10, 20, 20, 60, 20), 40, 21);
        assertHit(mark(Shape.PEN, null, 10, 10), 11, 11);
        assertHit(mark(Shape.ELLIPSE, null, 50, 40, 10, 10), 30, 25);
        assertHit(mark(Shape.HIGHLIGHT, null, 10, 10, 50, 20), 30, 15);
        assertHit(new Mark(Shape.TEXT, List.of(new double[]{10, 10}), 0xFF000000, 20, "Hallo\nWelt"), 30, 40);
        assertHit(new Mark(Shape.TEXT, List.of(new double[]{10, 10}), 0xFF000000, 20, null), 10, 15);
        assertHit(new Mark(Shape.STEP, List.of(new double[]{50, 25}), 0xFF000000, 20, "1"), 60, 30);
    }

    private static void assertHit(Mark m, double x, double y) {
        ImageEdit e = new ImageEdit(new BufferedImage(100, 50, BufferedImage.TYPE_INT_ARGB));
        e.add(Step.mark(m));
        assertNotNull(e.markAt(x, y, 1), m.shape().name());
        assertNull(e.markAt(99, 1, 1), m.shape() + " daneben");
    }

    @Test
    void numbersStepsInARow() {
        assertEquals(1, edit.nextNumber());
        edit.add(Step.mark(mark(Shape.STEP, "1", 10, 10)));
        edit.add(Step.mark(mark(Shape.LINE, null, 10, 10, 20, 20)));
        assertEquals(2, edit.nextNumber());
        edit.undo();
        edit.undo();
        assertEquals(1, edit.nextNumber());
    }

    /** Farben, dann ein Pfeil, dann gedreht: Die KI bekommt das gedrehte Bild, sonst laege ihre Auswahl daneben. */
    @Test
    void theAiSeesThePictureTurnedEvenWithMarksAfterTheColors() {
        edit.style(Style.NONE.with(Grade.Param.EXPOSURE, 0.5), false);
        edit.add(Step.mark(mark(Shape.ARROW, null, 1, 1, 20, 20)));
        edit.add(Step.reshape(img -> ImageOps.rotate(img, 1), a -> a.rotated(true)));
        assertEquals(50, edit.base().getWidth(), "gedreht: 50 breit");
        assertEquals(edit.render().getWidth(), edit.base().getWidth());
        assertEquals(0.5, edit.style().grade().get(Grade.Param.EXPOSURE), 1e-9);
    }
}
