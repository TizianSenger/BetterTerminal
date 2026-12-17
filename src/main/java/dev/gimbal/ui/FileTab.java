package dev.gimbal.ui;

import dev.gimbal.core.Texts;

import java.io.File;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;

/** Tab, der eine Datei zeigt. Dieselbe Datei gibt es nur einmal, der Explorer springt in ihren Ordner. */
public abstract class FileTab extends GimbalTab {
    private Path file;

    protected FileTab(Path file, String icon) {
        super(Texts.name(file), icon);
        show(file);
    }

    public Path file() {
        return file;
    }

    /** Windows unterscheidet keine Grossbuchstaben: "c:\\A.java" und "C:\\a.java" sind eine Datei und ein Tab. */
    public static String keyOf(Path file) {
        String path = file.toAbsolutePath().normalize().toString();
        return "file:" + (File.separatorChar == '\\' ? path.toLowerCase(Locale.ROOT) : path);
    }

    /** Fuer Tabs, die durch einen Ordner blaettern, z. B. den Bildbetrachter. */
    protected void show(Path newFile) {
        file = newFile;
        titleProperty().set(Texts.name(newFile));
        tooltipProperty().set(newFile.toString());
    }

    @Override
    public final String key() {
        return keyOf(file);
    }

    @Override
    public Optional<Path> directory() {
        return Optional.ofNullable(file.getParent());
    }
}
