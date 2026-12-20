package com.extralife.server;

import com.extralife.server.config.AppPaths;
import com.extralife.server.config.TlsBootstrap;
import com.extralife.server.system.DesktopWindow;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.nio.file.Path;

/**
 * Punto de entrada de ExtraLife Server.
 * <p>
 * Antes de arrancar Spring prepara el directorio de datos (%LOCALAPPDATA%\ExtraLife),
 * la base de datos SQLite y el certificado TLS autofirmado.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
@EnableAsync
public class ExtraLifeServerApplication {

    public static void main(String[] args) {
        Path dataDir = AppPaths.resolveDataDir();
        // Segunda ejecución del .exe con ExtraLife ya en marcha: solo abrir su ventana.
        boolean minimized = java.util.Arrays.asList(args).contains("--minimized");
        if (!Boolean.getBoolean("extralife.headless") && DesktopWindow.alreadyRunning(8080)) {
            if (!minimized) {
                DesktopWindow.open(8080, "", dataDir);
            }
            return;
        }
        AppPaths.prepare(dataDir);
        System.setProperty("extralife.data-dir", dataDir.toString());
        System.setProperty("spring.datasource.url", AppPaths.jdbcUrl(dataDir));
        System.setProperty("logging.file.path", dataDir.resolve("logs").toString());

        TlsBootstrap.Result tls = TlsBootstrap.ensureKeystore(dataDir.resolve("tls"));
        System.setProperty("server.ssl.enabled", "true");
        System.setProperty("server.ssl.key-store", tls.keystore().toUri().toString());
        System.setProperty("server.ssl.key-store-password", tls.password());
        System.setProperty("server.ssl.key-store-type", "PKCS12");
        System.setProperty("server.ssl.key-alias", TlsBootstrap.ALIAS);
        System.setProperty("extralife.tls.fingerprint", tls.fingerprint());

        boolean headless = Boolean.getBoolean("extralife.headless");
        new SpringApplicationBuilder(ExtraLifeServerApplication.class)
                .headless(headless)
                .run(args);
    }
}
