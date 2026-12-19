package com.extralife.server.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Locale;

/**
 * Separa estrictamente las dos superficies:
 * la API del móvil solo por el puerto HTTPS y el panel solo por el puerto local.
 * Además protege el panel frente a CSRF y DNS rebinding (cabecera propia + Host local).
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PortRoutingFilter extends OncePerRequestFilter {

    public static final String ADMIN_HEADER = "X-ExtraLife-Admin";

    private final ExtraLifeProperties props;

    public PortRoutingFilter(ExtraLifeProperties props) {
        this.props = props;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String path = req.getRequestURI();
        boolean api = path.startsWith("/api/");
        if (props.portRouting()) {
            boolean adminPort = req.getLocalPort() == props.adminPort();
            if (api == adminPort) {
                res.sendError(HttpServletResponse.SC_NOT_FOUND);
                return;
            }
            if (adminPort && !isLocalHost(req.getServerName())) {
                res.sendError(HttpServletResponse.SC_FORBIDDEN, "Host no permitido");
                return;
            }
        }
        if (path.startsWith("/admin/api/") && !"GET".equals(req.getMethod())
                && req.getHeader(ADMIN_HEADER) == null) {
            res.sendError(HttpServletResponse.SC_FORBIDDEN, "Falta la cabecera " + ADMIN_HEADER);
            return;
        }
        chain.doFilter(req, res);
    }

    private static boolean isLocalHost(String host) {
        String h = host == null ? "" : host.toLowerCase(Locale.ROOT);
        return h.equals("localhost") || h.equals("127.0.0.1") || h.equals("[::1]") || h.equals("::1");
    }
}
