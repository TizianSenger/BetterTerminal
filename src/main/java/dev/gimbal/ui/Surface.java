package dev.gimbal.ui;

import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.geometry.Point2D;
import javafx.scene.Node;

/** Eine Flaeche, die ein Bild oder Video vergroessert zeigt und ueber die sich etwas zeichnen laesst. */
public interface Surface {
    /** Punkt auf der Flaeche -> Bildpunkt. */
    Point2D toImage(double x, double y);

    /** Bildpunkt -> Punkt auf der Flaeche. */
    Point2D toStage(double x, double y);

    ReadOnlyDoubleProperty zoomProperty();

    /** Legt etwas ueber das Bild, etwa den Rahmen zum Zuschneiden. */
    void overlay(Node node);
}
