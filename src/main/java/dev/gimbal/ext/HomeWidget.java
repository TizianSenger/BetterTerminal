package dev.gimbal.ext;

import javafx.scene.layout.Region;

import java.util.function.Function;

/**
 * Ein Widget der Startseite. Groessen in Rasterfeldern; ein Feld ist je nach Fensterbreite 120 bis 220 Pixel
 * breit und 104 hoch. Das Widget wird erzeugt, wenn die Startseite aufgeht, und muss sich selbst aufraeumen,
 * sobald es die Szene verlaesst.
 */
public record HomeWidget(String id, String title, String description, int width, int height, int minWidth, int minHeight,
                         Function<AppContext, Region> create) {
}
