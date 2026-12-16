package dev.gimbal.ext;

/**
 * Einstieg fuer Erweiterungen. Implementierung in
 * {@code META-INF/services/dev.gimbal.ext.GimbalExtension} eintragen, dann ruft die App beim Start
 * {@link #register} auf. Die eingebauten Funktionen melden sich genauso an, siehe {@code dev.gimbal.BuiltinExtension}.
 */
@FunctionalInterface
public interface GimbalExtension {
    void register(AppContext app);
}
