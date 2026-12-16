package dev.gimbal.core;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.IOException;
import java.net.http.HttpClient;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * HTTP-Client, der auch in Firmennetzen funktioniert: Zertifikate gelten, wenn das mitgelieferte Java
 * oder der Windows-Zertifikatsspeicher ihnen vertraut, und der Proxy kommt aus den Windows-Einstellungen.
 */
public final class Http {
    private static final Logger LOG = Logger.getLogger(Http.class.getName());

    private Http() {}

    /** Muss vor dem ersten Netzzugriff laufen, Java liest die Einstellung nur einmal. */
    public static void useSystemProxy() {
        if (System.getProperty("java.net.useSystemProxies") == null) System.setProperty("java.net.useSystemProxies", "true");
    }

    public static HttpClient client() {
        HttpClient.Builder b = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL);
        try {
            SSLContext ssl = SSLContext.getInstance("TLS");
            ssl.init(null, new TrustManager[]{trust()}, null);
            b.sslContext(ssl);
        } catch (GeneralSecurityException | IOException e) {
            LOG.log(Level.WARNING, "Windows-Zertifikate nicht verfuegbar, es gelten nur die von Java", e);
        }
        return b.build();
    }

    static X509TrustManager trust() throws GeneralSecurityException, IOException {
        List<X509TrustManager> managers = new ArrayList<>(List.of(manager(null)));
        if (System.getProperty("os.name").startsWith("Windows")) {
            KeyStore windows = KeyStore.getInstance("Windows-ROOT");
            windows.load(null, null);
            managers.add(manager(windows));
        }
        return new AnyOf(managers);
    }

    private static X509TrustManager manager(KeyStore store) throws GeneralSecurityException {
        TrustManagerFactory f = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        f.init(store);
        return (X509TrustManager) f.getTrustManagers()[0];
    }

    /** Vertraut, wenn mindestens eine Quelle vertraut. Geprueft wird von jeder vollstaendig. */
    private record AnyOf(List<X509TrustManager> managers) implements X509TrustManager {
        @Override
        public void checkServerTrusted(X509Certificate[] chain, String type) throws CertificateException {
            CertificateException last = null;
            for (X509TrustManager m : managers) {
                try {
                    m.checkServerTrusted(chain, type);
                    return;
                } catch (CertificateException e) {
                    last = e;
                }
            }
            throw last;
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String type) throws CertificateException {
            throw new CertificateException("Gimbal accepts no connections");
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return managers.stream().flatMap(m -> Stream.of(m.getAcceptedIssuers())).toArray(X509Certificate[]::new);
        }
    }
}
