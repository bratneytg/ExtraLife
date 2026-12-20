package com.extralife.server.system;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Desktop;
import java.io.File;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Abre el panel como una ventana de aplicación propia (sin pestañas ni barra de direcciones) usando el modo
 * «app» de Microsoft Edge, que viene con Windows; si no está, Chrome; y si no, el navegador predeterminado.
 * Usa un perfil separado en el directorio de datos para que la ventana tenga su propio icono en la barra de tareas.
 */
public final class DesktopWindow {

    private static final Logger log = LoggerFactory.getLogger(DesktopWindow.class);

    private DesktopWindow() {
    }

    public static void open(int adminPort, String fragment, Path dataDir) {
        String url = "http://127.0.0.1:" + adminPort + "/" + (fragment == null ? "" : fragment);
        String browser = findAppBrowser();
        if (browser != null) {
            try {
                List<String> cmd = new ArrayList<>(List.of(browser,
                        "--app=" + url,
                        "--window-size=1280,860",
                        "--no-first-run", "--no-default-browser-check",
                        "--disable-features=Translate"));
                if (dataDir != null) {
                    cmd.add("--user-data-dir=" + dataDir.resolve("ventana"));
                }
                new ProcessBuilder(cmd).start();
                return;
            } catch (Exception e) {
                log.warn("No se pudo abrir la ventana con {}: {}", browser, e.getMessage());
            }
        }
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
            } else {
                new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
            }
        } catch (Exception e) {
            log.warn("No se pudo abrir el navegador: {}", e.getMessage());
        }
    }

    static String findAppBrowser() {
        List<String> candidates = new ArrayList<>();
        for (String env : List.of("ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA")) {
            String base = System.getenv(env);
            if (base != null) {
                candidates.add(base + "\\Microsoft\\Edge\\Application\\msedge.exe");
            }
        }
        for (String env : List.of("ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA")) {
            String base = System.getenv(env);
            if (base != null) {
                candidates.add(base + "\\Google\\Chrome\\Application\\chrome.exe");
            }
        }
        for (String c : candidates) {
            if (new File(c).isFile()) {
                return c;
            }
        }
        return null;
    }

    /** ¿Ya hay un ExtraLife escuchando en el puerto del panel? (segunda ejecución del .exe) */
    public static boolean alreadyRunning(int adminPort) {
        try {
            HttpURLConnection c = (HttpURLConnection) URI.create("http://127.0.0.1:" + adminPort + "/admin/api/settings")
                    .toURL().openConnection();
            c.setConnectTimeout(800);
            c.setReadTimeout(1500);
            int code = c.getResponseCode();
            c.disconnect();
            return code == 200;
        } catch (Exception e) {
            return false;
        }
    }
}
