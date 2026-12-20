package com.extralife.server.net;

import com.extralife.server.activity.ActivityService;
import com.extralife.server.settings.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Conexión por cable USB con el móvil, sin Wi-Fi ni datos móviles.
 * <p>
 * Cada pocos segundos busca móviles conectados con la depuración USB autorizada y les abre
 * {@code adb reverse tcp:8443 tcp:8443}: el puerto 8443 del móvil llega por el cable a este servidor.
 * La app Android lo usa como ruta «usb» (https://127.0.0.1:8443) con la misma huella fijada del certificado,
 * así que el tráfico sigue cifrado de extremo a extremo.
 * <p>
 * Necesita {@code adb.exe} (Android SDK Platform-Tools): se busca en el ajuste {@code usb.adbPath},
 * en el SDK de Android del usuario, en {@code platform-tools} junto a la aplicación y en el PATH.
 */
@Service
public class UsbBridgeService {

    private static final Logger log = LoggerFactory.getLogger(UsbBridgeService.class);

    public record Phone(String serial, String state, String model, boolean bridged, String error) {
    }

    public record Status(boolean enabled, String adbPath, boolean adbFound, List<Phone> phones, String error) {
    }

    private record Result(int exit, String out) {
        boolean ok() {
            return exit == 0;
        }
    }

    private final SettingsService settings;
    private final ActivityService activity;
    private final int apiPort;
    private final Map<String, Phone> phones = new ConcurrentHashMap<>();
    private volatile String adb;
    private volatile String lastError;

    public UsbBridgeService(SettingsService settings, ActivityService activity,
                            @Value("${server.port:8443}") int apiPort) {
        this.settings = settings;
        this.activity = activity;
        this.apiPort = apiPort;
    }

    public Status status() {
        return new Status(enabled(), adb, adb != null, List.copyOf(phones.values()), lastError);
    }

    public boolean enabled() {
        return settings.getBool(SettingsService.USB_ENABLED);
    }

    /** Busca adb.exe en los sitios habituales. */
    String locateAdb() {
        List<String> candidates = new ArrayList<>();
        String custom = settings.get(SettingsService.USB_ADB_PATH);
        if (custom != null && !custom.isBlank()) {
            candidates.add(custom.trim());
        }
        String appPath = System.getProperty("jpackage.app-path");
        if (appPath != null) {
            File dir = new File(appPath).getParentFile();
            candidates.add(new File(dir, "platform-tools\\adb.exe").getPath());
            candidates.add(new File(dir, "app\\platform-tools\\adb.exe").getPath());
        }
        String local = System.getenv("LOCALAPPDATA");
        if (local != null) {
            candidates.add(local + "\\Android\\Sdk\\platform-tools\\adb.exe");
        }
        for (String env : List.of("ANDROID_HOME", "ANDROID_SDK_ROOT")) {
            String v = System.getenv(env);
            if (v != null) {
                candidates.add(v + "\\platform-tools\\adb.exe");
            }
        }
        candidates.add("C:\\platform-tools\\adb.exe");
        for (String c : candidates) {
            if (new File(c).isFile()) {
                return new File(c).getAbsolutePath();
            }
        }
        String path = System.getenv("PATH");
        if (path != null) {
            for (String dir : path.split(File.pathSeparator)) {
                File f = new File(dir, "adb.exe");
                if (f.isFile()) {
                    return f.getAbsolutePath();
                }
            }
        }
        return null;
    }

    @Scheduled(fixedDelayString = "PT4S", initialDelayString = "PT5S")
    public void poll() {
        if (!enabled()) {
            phones.clear();
            return;
        }
        if (adb == null || !new File(adb).isFile()) {
            adb = locateAdb();
            if (adb == null) {
                lastError = "No se encuentra adb.exe (Android SDK Platform-Tools)";
                phones.clear();
                return;
            }
        }
        try {
            Result r = run(List.of(adb, "devices", "-l"), 10);
            if (!r.ok()) {
                lastError = "adb devices falló: " + r.out().strip();
                return;
            }
            lastError = null;
            Set<String> seen = ConcurrentHashMap.newKeySet();
            for (String line : r.out().split("\\R")) {
                line = line.strip();
                if (line.isEmpty() || line.startsWith("List of devices") || line.startsWith("*")) {
                    continue;
                }
                String[] parts = line.split("\\s+");
                if (parts.length < 2) {
                    continue;
                }
                String serial = parts[0];
                String state = parts[1];
                String model = null;
                for (String p : parts) {
                    if (p.startsWith("model:")) {
                        model = p.substring(6).replace('_', ' ');
                    }
                }
                seen.add(serial);
                phones.put(serial, ensureBridge(serial, state, model));
            }
            phones.keySet().retainAll(seen);
        } catch (Exception e) {
            lastError = e.getMessage();
            log.debug("Sondeo USB fallido", e);
        }
    }

    private Phone ensureBridge(String serial, String state, String model) throws IOException, InterruptedException {
        if (!"device".equals(state)) {
            String why = "unauthorized".equals(state)
                    ? "Acepta en el móvil el aviso «¿Permitir depuración USB?»"
                    : "Estado del móvil: " + state;
            return new Phone(serial, state, model, false, why);
        }
        String rule = "tcp:" + apiPort;
        Result list = run(List.of(adb, "-s", serial, "reverse", "--list"), 10);
        if (list.ok() && list.out().contains(rule + " " + rule)) {
            return new Phone(serial, state, model, true, null);
        }
        Result r = run(List.of(adb, "-s", serial, "reverse", rule, rule), 10);
        Phone previous = phones.get(serial);
        if (r.ok()) {
            if (previous == null || !previous.bridged()) {
                activity.info(null, "USB", "Móvil conectado por cable: " + (model != null ? model : serial)
                        + " (puerto " + apiPort + " redirigido por USB)");
            }
            return new Phone(serial, state, model, true, null);
        }
        return new Phone(serial, state, model, false, r.out().strip());
    }

    /** Fuerza un sondeo inmediato (botón «Buscar ahora» del panel). */
    public Status refresh() {
        adb = null;
        poll();
        return status();
    }

    public Map<String, Object> view() {
        Status s = status();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", s.enabled());
        m.put("adbFound", s.adbFound());
        m.put("adbPath", s.adbPath());
        m.put("port", apiPort);
        m.put("phones", s.phones());
        m.put("error", s.error());
        return m;
    }

    private static Result run(List<String> cmd, int timeoutSeconds) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        Process p = pb.start();
        byte[] out;
        try (var in = p.getInputStream()) {
            if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return new Result(-1, "Tiempo agotado: " + String.join(" ", cmd));
            }
            out = in.readAllBytes();
        }
        return new Result(p.exitValue(), new String(out, StandardCharsets.UTF_8));
    }
}
