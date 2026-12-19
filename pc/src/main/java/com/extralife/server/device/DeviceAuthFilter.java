package com.extralife.server.device;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;

/** Autenticación por token de dispositivo para /api/v1/** (salvo ping y pair). */
@Component
@Order(10)
public class DeviceAuthFilter extends OncePerRequestFilter {

    public static final String ATTR = "extralife.device";
    private static final Set<String> PUBLIC = Set.of("/api/v1/ping", "/api/v1/pair");

    private final DeviceService devices;

    public DeviceAuthFilter(DeviceService devices) {
        this.devices = devices;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String p = request.getRequestURI();
        return !p.startsWith("/api/") || PUBLIC.contains(p);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String header = req.getHeader("Authorization");
        String token = header != null && header.startsWith("Bearer ") ? header.substring(7).trim() : null;
        Optional<Device> device = devices.authenticate(token);
        if (device.isEmpty()) {
            res.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            res.setContentType("application/json");
            res.getWriter().write("{\"error\":\"UNAUTHORIZED\",\"message\":\"Token no válido o revocado\"}");
            return;
        }
        req.setAttribute(ATTR, device.get());
        chain.doFilter(req, res);
    }
}
