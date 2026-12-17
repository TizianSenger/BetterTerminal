package dev.gimbal.files;

import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;
import javafx.scene.shape.Rectangle;

/**
 * Zeigt von einem zu breiten Inhalt das Ende, den Anfang holt das Mausrad. Ein ScrollPane merkt sich stattdessen einen
 * Anteil und rutscht bei jeder neuen Breite wieder an den Anfang.
 */
final class EndPane extends Region {
    private final Region content;
    private final Rectangle clip = new Rectangle();
    private double back;

    EndPane(Region content) {
        this.content = content;
        getChildren().add(content);
        setClip(clip);
        setMinWidth(0);
        addEventHandler(ScrollEvent.SCROLL, e -> {
            back += e.getDeltaY() + e.getDeltaX();
            requestLayout();
            e.consume();
        });
    }

    void showEnd() {
        back = 0;
        requestLayout();
    }

    @Override
    protected double computePrefWidth(double height) { return content.prefWidth(-1); }

    @Override
    protected void layoutChildren() {
        double w = Math.ceil(content.prefWidth(-1));
        double hidden = Math.max(0, w - getWidth());
        back = Math.max(0, Math.min(hidden, back));
        content.resizeRelocate(back - hidden, 0, w, getHeight());
        clip.setWidth(getWidth());
        clip.setHeight(getHeight());
    }
}
