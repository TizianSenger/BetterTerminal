package dev.gimbal.ui;

import com.github.weisj.jsvg.SVGDocument;
import com.github.weisj.jsvg.parser.LoaderContext;
import com.github.weisj.jsvg.parser.SVGLoader;
import com.github.weisj.jsvg.parser.resources.ResourcePolicy;
import com.github.weisj.jsvg.view.FloatSize;
import com.github.weisj.jsvg.view.ViewBox;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.image.Image;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/** Zeichnet SVG-Dateien als Bild. Verweise nach draussen werden nicht geladen: Ein Bild soll nicht ins Netz greifen. */
final class Svg {
    /** Kleine Symbole werden groesser gezeichnet, damit sie beim Hineinzoomen scharf bleiben. */
    static final int MIN_SIDE = 1024;
    /** Riesige Angaben im SVG sollen nicht den Speicher sprengen. */
    static final int MAX_SIDE = 4096;
    /** Ohne Groessenangabe im SVG. */
    static final float FALLBACK = 512;

    private Svg() {}

    static Image render(Path file) throws IOException {
        SVGDocument doc;
        LoaderContext context = LoaderContext.builder().externalResourcePolicy(ResourcePolicy.DENY_EXTERNAL).build();
        try (InputStream in = Files.newInputStream(file)) {
            doc = new SVGLoader().load(in, file.toUri(), context);
        } catch (RuntimeException e) {
            throw new IOException("Can't read SVG: " + e.getMessage(), e);
        }
        if (doc == null) throw new IOException("Can't read SVG");
        FloatSize size = doc.size();
        float w = size.width > 0 ? size.width : FALLBACK;
        float h = size.height > 0 ? size.height : FALLBACK;
        double scale = scale(w, h);
        int pw = Math.max(1, (int) Math.round(w * scale));
        int ph = Math.max(1, (int) Math.round(h * scale));
        BufferedImage image = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            doc.render((java.awt.Component) null, g, new ViewBox(0, 0, pw, ph));
        } catch (RuntimeException e) {
            throw new IOException("Can't draw SVG: " + e.getMessage(), e);
        } finally {
            g.dispose();
        }
        return SwingFXUtils.toFXImage(image, null);
    }

    /** Vergroesserung, mit der die laengere Seite zwischen MIN_SIDE und MAX_SIDE landet. */
    static double scale(double w, double h) {
        double longer = Math.max(w, h);
        if (longer < MIN_SIDE) return MIN_SIDE / longer;
        if (longer > MAX_SIDE) return MAX_SIDE / longer;
        return 1;
    }
}
