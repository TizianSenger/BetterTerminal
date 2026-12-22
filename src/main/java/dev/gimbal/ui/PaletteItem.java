package dev.gimbal.ui;

/**
 * Ein Eintrag der Schnellauswahl.
 *
 * @param action null bei einer Ueberschrift; die laesst sich weder waehlen noch ausfuehren
 */
public record PaletteItem(String title, String subtitle, String icon, String shortcut, Runnable action) {
    /** Eine Ueberschrift ueber einer Gruppe, etwa "Git". */
    public static PaletteItem header(String title) {
        return new PaletteItem(title, "", null, "", null);
    }

    public boolean header() {
        return action == null;
    }
}
