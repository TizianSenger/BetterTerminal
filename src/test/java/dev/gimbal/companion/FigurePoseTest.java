package dev.gimbal.companion;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.*;

/** Jede Haltung der Figur, zu mehreren Zeitpunkten und mit allem Zubehoer, gerechnet und gezeichnet. */
class FigurePoseTest {
    private static boolean drawn(BufferedImage img) {
        for (int y = 0; y < img.getHeight(); y += 4) {
            for (int x = 0; x < img.getWidth(); x += 4) if ((img.getRGB(x, y) >>> 24) != 0) return true;
        }
        return false;
    }

    @Test
    void everyStateAtEveryMomentDraws() {
        FigureRenderer renderer = new FigureRenderer(96);
        renderer.setShell(0x3366cc);
        FigureRenderer.Frame frame = null;
        for (FigurePose.State state : FigurePose.State.values()) {
            for (double t : new double[]{0, 0.05, 0.3, 0.9, 1.7, 2.5, 3.9, 6.2, 11}) {
                for (int variant = 0; variant < 4; variant++) {
                    FigurePose.Input in = new FigurePose.Input();
                    in.state = state;
                    in.t = t;
                    in.lookX = variant - 1.5;
                    in.lookY = 0.5 - variant / 3.0;
                    in.hat = variant == 1;
                    in.phones = variant >= 2;
                    in.music = variant == 3;
                    in.level = variant / 3.0;
                    in.progress = variant == 0 ? Double.NaN : variant / 3.0;
                    in.spin = t;
                    in.wheel = variant == 2 ? t : Double.NaN;
                    in.dir = variant % 2 == 0 ? 1 : -1;
                    in.total = variant * 3;
                    in.pass = variant * 2;
                    in.fail = variant;
                    FigurePose pose = FigurePose.of(in);
                    assertNotNull(pose);
                    BufferedImage face = new BufferedImage(512, 256, BufferedImage.TYPE_INT_ARGB);
                    pose.drawFace(face);
                    frame = FigureRenderer.Frame.next(frame, pose, 0.016);
                }
            }
            assertTrue(drawn(renderer.render(frame)), "die Figur ist zu sehen: " + state);
        }
    }

    @Test
    void musicNotesFlyAndFade() {
        BufferedImage image = new BufferedImage(200, 200, BufferedImage.TYPE_INT_ARGB);
        for (double s = 0; s < 6; s += 0.37) MusicNotes.draw(image, s);
        assertTrue(drawn(image));
    }
}
