package com.extralife.server.net;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Calcula las direcciones por las que el móvil puede llegar al PC (orden de preferencia). */
@Service
public class NetworkService {

    /** type: lan | tailscale | magicdns | funnel. pinned=false → certificado público (Funnel). */
    public record Endpoint(String type, String url, boolean pinned) {
    }

    private final TailscaleService tailscale;
    private final int apiPort;

    public NetworkService(TailscaleService tailscale, @Value("${server.port:8443}") int apiPort) {
        this.tailscale = tailscale;
        this.apiPort = apiPort;
    }

    public List<String> lanAddresses() {
        List<String> out = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) {
                    continue;
                }
                String name = (ni.getDisplayName() + " " + ni.getName()).toLowerCase();
                if (name.contains("tailscale") || name.contains("vmware") || name.contains("virtualbox")
                        || name.contains("hyper-v") || name.contains("wsl")) {
                    continue;
                }
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                        out.add(a.getHostAddress());
                    }
                }
            }
        } catch (Exception ignored) {
            // sin interfaces: lista vacía
        }
        return out;
    }

    public List<Endpoint> endpoints() {
        List<Endpoint> list = new ArrayList<>();
        for (String ip : lanAddresses()) {
            list.add(new Endpoint("lan", "https://" + ip + ":" + apiPort, true));
        }
        TailscaleService.Status ts = tailscale.status();
        String tsIp = tailscale.ipv4();
        if (tsIp != null) {
            list.add(new Endpoint("tailscale", "https://" + tsIp + ":" + apiPort, true));
        }
        if (ts.dnsName() != null) {
            list.add(new Endpoint("magicdns", "https://" + ts.dnsName() + ":" + apiPort, true));
        }
        String funnel = tailscale.funnelUrl();
        if (funnel != null) {
            list.add(new Endpoint("funnel", funnel, false));
        }
        return list;
    }
}
