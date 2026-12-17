package dev.gimbal.ui;

import com.fasterxml.jackson.core.JacksonException;
import dev.gimbal.core.Json;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Die offenen Tabs fuer den naechsten Start. Gemerkt werden nur Orte, kein Inhalt: Ungespeichertes und die Ausgabe
 * der Terminals gehoeren nicht dazu.
 *
 * @param active Nummer des aktiven Tabs, -1 = keiner davon
 */
record SavedTabs(List<Entry> tabs, int active) {
    private static final Logger LOG = Logger.getLogger(SavedTabs.class.getName());
    static final SavedTabs NONE = new SavedTabs(List.of(), -1);

    /** @param shell Shell eines Terminals; leer bei Dateien */
    record Entry(String path, String shell) {}

    static SavedTabs load(Path file) {
        if (!Files.isRegularFile(file)) return NONE;
        try {
            SavedTabs s = Json.MAPPER.readValue(file.toFile(), SavedTabs.class);
            if (s == null || s.tabs == null) return NONE;
            boolean complete = s.tabs.stream().allMatch(e -> e != null && e.path != null && e.shell != null);
            return complete ? s : NONE;
        } catch (JacksonException e) {
            LOG.log(Level.WARNING, "Gemerkte Tabs sind nicht lesbar", e);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Gemerkte Tabs nicht gelesen", e);
        }
        return NONE;
    }

    /** Erst daneben schreiben: Ein Absturz mittendrin darf die alte Liste nicht zerstoeren. */
    void save(Path file) {
        Path next = file.resolveSibling(file.getFileName() + ".neu");
        try {
            Json.MAPPER.writeValue(next.toFile(), this);
            Files.move(next, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "Offene Tabs nicht gemerkt", e);
        }
    }
}
