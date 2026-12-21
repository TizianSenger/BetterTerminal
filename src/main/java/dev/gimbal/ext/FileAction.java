package dev.gimbal.ext;

import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/** Ein Eintrag im Menue einer Datei im Explorer, der nur bei passenden Dateien steht. */
public record FileAction(String title, String icon, Predicate<Path> accepts, BiConsumer<AppContext, Path> run) {
}
