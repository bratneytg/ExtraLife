package com.extralife.server.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuración externa (application.yml, variables de entorno EXTRALIFE_*, o -D).
 * Lo que el usuario cambia desde el panel se guarda en la tabla {@code setting}.
 */
@ConfigurationProperties(prefix = "extralife")
public record ExtraLifeProperties(
        String dataDir,
        int adminPort,
        boolean portRouting,
        String defaultRoot,
        Tls tls
) {
    public record Tls(String fingerprint) {
    }

    public String fingerprint() {
        return tls == null || tls.fingerprint() == null ? "" : tls.fingerprint();
    }
}
