package com.extralife.server.net;

import com.extralife.server.activity.ActivityService;
import com.extralife.server.settings.SettingsService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Integración con la CLI de Tailscale (ya instalada en el PC): estado, IP 100.x, nombre MagicDNS
 * y activación de Funnel para acceso sin la app de Tailscale en el móvil.
 */
@Service
public class TailscaleService {

    private static final Logger log = LoggerFactory.getLogger(TailscaleService.class);

    public record Status(boolean installed, boolean running, String backendState, String hostName, String dnsName,
                         List<String> ips, String tailnet, String error) {
    }

    public record CommandResult(boolean ok, int exitCode, String output) {
    }

    static final class NotInstalledException extends RuntimeException {
        NotInstalledException(Throwable cause) {
            super(cause);
        }
    }

    private final ObjectMapper mapper;
    private final SettingsService settings;
    private final ActivityService activity;
    private final int apiPort;
    private volatile Status cached;
    private volatile long cachedAt;

    public TailscaleService(ObjectMapper mapper, SettingsService settings, ActivityService activity,
                            @Value("${server.port:8443}") int apiPort) {
        this.mapper = mapper;
        this.settings = settings;
        this.activity = activity;
        this.apiPort = apiPort;
    }

    public String executable() {
        File pf = new File("C:\\Program Files\\Tailscale\\tailscale.exe");
        return pf.exists() ? pf.getAbsolutePath() : "tailscale";
    }

    public Status status() {
        if (cached != null && System.currentTimeMillis() - cachedAt < 15_000) {
            return cached;
        }
        Status s;
        try {
            CommandResult r = run(List.of(executable(), "status", "--json"), 10);
            if (!r.ok() && r.output().isBlank()) {
                s = new Status(true, false, "Unknown", null, null, List.of(), null, "tailscale status falló");
            } else {
                JsonNode root = mapper.readTree(r.output());
                JsonNode self = root.path("Self");
                List<String> ips = new ArrayList<>();
                self.path("TailscaleIPs").forEach(n -> ips.add(n.asText()));
                String dns = self.path("DNSName").asText("");
                if (dns.endsWith(".")) {
                    dns = dns.substring(0, dns.length() - 1);
                }
                String backend = root.path("BackendState").asText("Unknown");
                String tailnet = root.path("CurrentTailnet").path("Name").asText(null);
                s = new Status(true, "Running".equals(backend), backend, self.path("HostName").asText(null),
                        dns.isBlank() ? null : dns, ips, tailnet, null);
            }
        } catch (NotInstalledException e) {
            s = new Status(false, false, "NotInstalled", null, null, List.of(), null,
                    "Tailscale no está instalado o no se encuentra");
        } catch (Exception e) {
            s = new Status(true, false, "Unknown", null, null, List.of(), null, e.getMessage());
        }
        cached = s;
        cachedAt = System.currentTimeMillis();
        return s;
    }

    public String ipv4() {
        return status().ips().stream().filter(ip -> ip.contains(".")).findFirst().orElse(null);
    }

    public boolean funnelEnabled() {
        return settings.getBool(SettingsService.FUNNEL_ENABLED);
    }

    public String funnelUrl() {
        String dns = status().dnsName();
        return funnelEnabled() && dns != null ? "https://" + dns : null;
    }

    /** Publica la API (no el panel) en https://&lt;equipo&gt;.&lt;tailnet&gt;.ts.net mediante Tailscale Funnel. */
    public CommandResult enableFunnel() {
        CommandResult r;
        try {
            r = run(List.of(executable(), "funnel", "--bg", "https+insecure://localhost:" + apiPort), 30);
        } catch (Exception e) {
            r = new CommandResult(false, -1, e.getMessage());
        }
        if (r.ok()) {
            settings.put(SettingsService.FUNNEL_ENABLED, "true");
            activity.info(null, "FUNNEL", "Tailscale Funnel activado: " + funnelUrl());
        } else {
            activity.warn(null, "FUNNEL", "No se pudo activar Funnel: " + r.output());
        }
        return r;
    }

    public CommandResult disableFunnel() {
        CommandResult r;
        try {
            r = run(List.of(executable(), "funnel", "--https=443", "off"), 30);
        } catch (Exception e) {
            r = new CommandResult(false, -1, e.getMessage());
        }
        settings.put(SettingsService.FUNNEL_ENABLED, "false");
        activity.info(null, "FUNNEL", "Tailscale Funnel desactivado");
        return r;
    }

    public CommandResult funnelStatus() {
        try {
            return run(List.of(executable(), "funnel", "status"), 10);
        } catch (Exception e) {
            return new CommandResult(false, -1, e.getMessage());
        }
    }

    private CommandResult run(List<String> cmd, int timeoutSeconds) throws IOException, InterruptedException {
        Process p;
        try {
            p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        } catch (IOException e) {
            throw new NotInstalledException(e);
        }
        p.getOutputStream().close();
        // Leer en paralelo: si la salida supera el búfer del pipe, el proceso se bloquearía.
        java.util.concurrent.CompletableFuture<byte[]> out = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                return p.getInputStream().readAllBytes();
            } catch (IOException e) {
                return new byte[0];
            }
        });
        if (!p.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            log.warn("Tiempo agotado ejecutando {}", cmd);
            return new CommandResult(false, -1, "(tiempo agotado)");
        }
        String text;
        try {
            text = new String(out.get(5, TimeUnit.SECONDS), StandardCharsets.UTF_8).trim();
        } catch (Exception e) {
            text = "";
        }
        return new CommandResult(p.exitValue() == 0, p.exitValue(), text);
    }
}
