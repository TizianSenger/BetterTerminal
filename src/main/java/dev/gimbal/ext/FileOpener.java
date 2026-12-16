package dev.gimbal.ext;

import dev.gimbal.ui.GimbalTab;

import java.nio.file.Path;
import java.util.function.BiFunction;
import java.util.function.Predicate;

/** Verbindet Dateiarten mit einem Tab. Der zuletzt registrierte passende gewinnt. */
public record FileOpener(String id, Predicate<Path> accepts, BiFunction<AppContext, Path, GimbalTab> open) {
}
