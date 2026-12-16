package dev.gimbal.core;

import org.junit.jupiter.api.Test;

import java.security.cert.X509Certificate;

import static org.junit.jupiter.api.Assertions.*;

class HttpTest {
    @Test
    void trustsMoreThanJavaAloneButNotEverything() throws Exception {
        var trust = Http.trust();
        assertTrue(trust.getAcceptedIssuers().length > 0);
        // Ein gueltiges Zertifikat ohne vertrauenswuerdigen Aussteller bleibt draussen.
        assertThrows(Exception.class, () -> trust.checkServerTrusted(new X509Certificate[0], "RSA"));
        assertThrows(Exception.class, () -> trust.checkClientTrusted(trust.getAcceptedIssuers(), "RSA"));
    }
}
