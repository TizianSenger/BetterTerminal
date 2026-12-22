package dev.gimbal.ui;

import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.model.Codec;
import org.fxmisc.richtext.model.StyledSegment;
import org.reactfx.util.Tuple2;

import java.util.Collection;
import java.util.Optional;

/**
 * Ein {@link CodeArea}, das nur reinen Text in die Zwischenablage legt und liest. RichTextFX legt sonst zusaetzlich
 * die Formatierung als eigenes Format ab und liest sie beim Einfuegen als {@code byte[]}; JavaFX liefert sie unter
 * Windows aber als {@code ByteBuffer}, und Einfuegen nach Kopieren im selben Programm warf eine Ausnahme. Die Farben
 * kommen ohnehin vom Hervorheben, mitkopiert braeuchte sie niemand.
 */
public class PlainCodeArea extends CodeArea {
    public PlainCodeArea() {
        super();
    }

    public PlainCodeArea(String text) {
        super(text);
    }

    @Override
    public Optional<Tuple2<Codec<Collection<String>>, Codec<StyledSegment<String, Collection<String>>>>> getStyleCodecs() {
        return Optional.empty();
    }
}
