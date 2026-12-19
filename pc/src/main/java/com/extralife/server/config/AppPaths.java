package com.extralife.server.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Rutas del directorio de datos de la aplicación (BD, TLS, registros). No contiene fotos. */
public final class AppPaths {

    private AppPaths() {
    }

    public static Path resolveDataDir() {
        String override = System.getProperty("extralife.data-dir", System.getenv("EXTRALIFE_DATA_DIR"));
        if (override != null && !override.isBlank()) {
            return Path.of(override).toAbsolutePath();
        }
        String local = System.getenv("LOCALAPPDATA");
        if (local != null && !local.isBlank()) {
            return Path.of(local, "ExtraLife");
        }
        return Path.of(System.getProperty("user.home"), ".extralife");
    }

    public static void prepare(Path dataDir) {
        try {
            Files.createDirectories(dataDir.resolve("logs"));
            Files.createDirectories(dataDir.resolve("tls"));
        } catch (IOException e) {
            throw new UncheckedIOException("No se pudo crear el directorio de datos " + dataDir, e);
        }
    }

    public static String jdbcUrl(Path dataDir) {
        return "jdbc:sqlite:" + dataDir.resolve("extralife.db").toString().replace('\\', '/')
                + "?journal_mode=WAL&busy_timeout=15000&foreign_keys=on";
    }
}
