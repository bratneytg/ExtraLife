package com.extralife.server.system;

import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Arranque con Windows mediante HKCU\Software\Microsoft\Windows\CurrentVersion\Run (sin permisos de admin). */
@Service
public class AutostartService {

    private static final String KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run";
    private static final String VALUE = "ExtraLife";

    public boolean supported() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    public boolean isEnabled() {
        if (!supported()) {
            return false;
        }
        return run(List.of("reg", "query", KEY, "/v", VALUE)) == 0;
    }

    public void setEnabled(boolean enabled) {
        if (!supported()) {
            throw new IllegalStateException("Solo disponible en Windows");
        }
        int code = enabled
                ? run(List.of("reg", "add", KEY, "/v", VALUE, "/t", "REG_SZ", "/d", launchCommand(), "/f"))
                : run(List.of("reg", "delete", KEY, "/v", VALUE, "/f"));
        if (code != 0 && enabled) {
            throw new IllegalStateException("No se pudo modificar el registro (código " + code + ")");
        }
    }

    /** Comando de arranque: el .exe de jpackage si existe; si no, javaw -jar. */
    public String launchCommand() {
        String appPath = System.getProperty("jpackage.app-path");
        if (appPath != null && !appPath.isBlank()) {
            return "\"" + appPath + "\" --minimized";
        }
        String javaw = new File(System.getProperty("java.home"), "bin\\javaw.exe").getAbsolutePath();
        String jar;
        try {
            jar = new File(AutostartService.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                    .getAbsolutePath();
        } catch (Exception e) {
            jar = "extralife-server.jar";
        }
        if (jar.contains("!")) {
            jar = jar.substring(0, jar.indexOf('!'));
        }
        if (jar.startsWith("file:")) {
            jar = jar.substring(5);
        }
        return "\"" + javaw + "\" -jar \"" + jar + "\" --minimized";
    }

    private static int run(List<String> cmd) {
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            p.getInputStream().transferTo(java.io.OutputStream.nullOutputStream());
            if (!p.waitFor(10, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return -1;
            }
            return p.exitValue();
        } catch (Exception e) {
            return -1;
        }
    }

    @SuppressWarnings("unused")
    private static String utf8(byte[] b) {
        return new String(b, StandardCharsets.UTF_8);
    }
}
