package dev.gimbal.media;

import javafx.beans.property.ReadOnlyBooleanProperty;

/** Was Bild-, Ton- und Videobearbeitung dem Betrachter gegenueber gemeinsam haben. */
public interface MediaEditor {
    /** True bei ungespeicherten Aenderungen. */
    ReadOnlyBooleanProperty modifiedProperty();

    void focus();

    /** @param command Name eines Befehls ohne "media." */
    void command(String command);

    /** Vor dem Schliessen: fragt bei ungespeicherten Aenderungen. @return false haelt den Tab offen */
    boolean confirmClose();

    /** Haelt alles an und gibt Dateien frei. */
    default void dispose() {}
}
