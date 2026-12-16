package dev.nox.ext;

/**
 * Einstieg fuer Erweiterungen. Implementierung in
 * {@code META-INF/services/dev.nox.ext.NoxExtension} eintragen, dann ruft die App beim Start
 * {@link #register} auf. Die eingebauten Funktionen melden sich genauso an, siehe {@code dev.nox.BuiltinExtension}.
 */
public interface NoxExtension {
    void register(AppContext app);
}
