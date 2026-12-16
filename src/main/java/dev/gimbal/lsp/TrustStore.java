package dev.gimbal.lsp;

import dev.gimbal.core.PathUtil;
import dev.gimbal.terminal.ShellRegistry;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.util.Enumeration;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Zertifikate fuer den Sprachserver, der Maven-Abhaengigkeiten laedt: die des benutzten JDK (also auch
 * eigene Firmen-Zertifikate darin) plus die aus dem Windows-Speicher. Das JDK selbst bleibt unveraendert.
 */
final class TrustStore {
    private static final Logger LOG = Logger.getLogger(TrustStore.class.getName());
    /** Schuetzt nichts Geheimes: Der Speicher enthaelt nur oeffentliche Zertifikate. */
    private static final char[] PASSWORD = "changeit".toCharArray();

    private TrustStore() {}

    static List<String> arguments(Path jdk, Path target) {
        if (!ShellRegistry.isWindows()) return List.of();
        try {
            KeyStore merged = KeyStore.getInstance("PKCS12");
            merged.load(null, null);
            Path cacerts = jdk.resolve("lib/security/cacerts");
            try (InputStream in = Files.newInputStream(cacerts)) {
                KeyStore java = KeyStore.getInstance(KeyStore.getDefaultType());
                java.load(in, null); // ohne Passwort: Zertifikate sind auch so lesbar
                copy(java, merged, "jdk");
            }
            KeyStore windows = KeyStore.getInstance("Windows-ROOT");
            windows.load(null, null);
            copy(windows, merged, "windows");
            if (merged.size() == 0) return List.of();
            PathUtil.createParents(target);
            try (OutputStream out = Files.newOutputStream(target)) {
                merged.store(out, PASSWORD);
            }
            return List.of("-Djavax.net.ssl.trustStore=" + target, "-Djavax.net.ssl.trustStoreType=PKCS12",
                    "-Djavax.net.ssl.trustStorePassword=changeit", "-Djava.net.useSystemProxies=true");
        } catch (IOException | GeneralSecurityException e) {
            LOG.log(Level.INFO, "Es gelten nur die Zertifikate des JDK", e);
            return List.of("-Djava.net.useSystemProxies=true");
        }
    }

    private static void copy(KeyStore from, KeyStore to, String prefix) throws GeneralSecurityException {
        int i = 0;
        for (Enumeration<String> e = from.aliases(); e.hasMoreElements(); ) {
            String alias = e.nextElement();
            Certificate c = from.isCertificateEntry(alias) ? from.getCertificate(alias) : null;
            if (c != null) to.setCertificateEntry(prefix + "-" + i++, c);
        }
    }
}
