package dev.gimbal.editor;

import javafx.geometry.Orientation;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Region;

/** Tabelle oder Code in der Markdown-Ansicht: so breit wie die Seite, und wenn das nicht reicht, waagerecht zu schieben. */
final class WideBox extends ScrollPane {
    private static final double BAR = 12;
    private final Region content;

    /** @param page bekommt das Mausrad, damit die Seite nicht an diesem Kasten haengen bleibt */
    WideBox(Region content, Region page) {
        super(content);
        this.content = content;
        setFitToWidth(true);
        setVbarPolicy(ScrollBarPolicy.NEVER);
        setMinWidth(0);
        addEventFilter(ScrollEvent.SCROLL, e -> {
            if (Math.abs(e.getDeltaY()) <= Math.abs(e.getDeltaX())) return;
            e.consume();
            page.fireEvent(e.copyFor(page, page));
        });
    }

    @Override
    public Orientation getContentBias() { return Orientation.HORIZONTAL; }

    /** Der ScrollPane rechnet seinen Balken nicht ein, dann fehlte die letzte Zeile. */
    @Override
    protected double computePrefHeight(double width) {
        double needed = content.minWidth(-1);
        boolean bar = width > 0 && needed > width;
        return Math.ceil(content.prefHeight(Math.max(width, needed))) + (bar ? BAR : 0);
    }

    @Override
    protected double computeMinHeight(double width) { return computePrefHeight(width); }
}
