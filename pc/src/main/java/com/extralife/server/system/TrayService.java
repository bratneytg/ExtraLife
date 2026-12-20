package com.extralife.server.system;

import com.extralife.server.config.ExtraLifeProperties;
import com.extralife.server.device.DeviceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.awt.AWTException;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;

/** Icono en la bandeja del sistema con accesos rápidos al panel. */
@Component
public class TrayService {

    private static final Logger log = LoggerFactory.getLogger(TrayService.class);

    private final ExtraLifeProperties props;
    private final ConfigurableApplicationContext context;
    private final DeviceService devices;
    private final ApplicationArguments args;
    private TrayIcon icon;

    public TrayService(ExtraLifeProperties props, ConfigurableApplicationContext context, DeviceService devices,
                       ApplicationArguments args) {
        this.props = props;
        this.context = context;
        this.devices = devices;
        this.args = args;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void install() {
        if (GraphicsEnvironment.isHeadless() || !SystemTray.isSupported()) {
            log.info("Bandeja del sistema no disponible (modo sin interfaz)");
            return;
        }
        try {
            PopupMenu menu = new PopupMenu();
            MenuItem open = new MenuItem("Abrir ExtraLife");
            open.addActionListener(e -> openPanel(""));
            MenuItem pair = new MenuItem("Vincular un móvil…");
            pair.addActionListener(e -> openPanel("#/vincular"));
            MenuItem usb = new MenuItem("Cable USB…");
            usb.addActionListener(e -> openPanel("#/usb"));
            MenuItem archive = new MenuItem("Archivo de fotos…");
            archive.addActionListener(e -> openPanel("#/archivo"));
            MenuItem quit = new MenuItem("Salir");
            quit.addActionListener(e -> {
                SystemTray.getSystemTray().remove(icon);
                new Thread(() -> System.exit(org.springframework.boot.SpringApplication.exit(context))).start();
            });
            menu.add(open);
            menu.add(pair);
            menu.add(archive);
            menu.add(usb);
            menu.addSeparator();
            menu.add(quit);
            icon = new TrayIcon(drawIcon(), "ExtraLife — archivo de fotos", menu);
            icon.setImageAutoSize(true);
            icon.addActionListener(e -> openPanel(""));
            SystemTray.getSystemTray().add(icon);
            boolean minimized = args.containsOption("minimized") || args.getNonOptionArgs().contains("--minimized");
            if (!minimized) {
                openPanel(devices.list().isEmpty() ? "#/vincular" : "");
            }
        } catch (AWTException e) {
            log.warn("No se pudo crear el icono de bandeja: {}", e.getMessage());
        }
    }

    public void notify(String title, String message) {
        if (icon != null) {
            icon.displayMessage(title, message, TrayIcon.MessageType.INFO);
        }
    }

    public void openPanel(String fragment) {
        DesktopWindow.open(props.adminPort(), fragment, java.nio.file.Path.of(props.dataDir()));
    }

    /** Icono de la bandeja (mismo diseño plano que la app), dibujado en Java2D. */
    static Image drawIcon() {
        int s = 64;
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        var g = img.createGraphics();
        // Icono plano: fondo blanco y baúl de cuatro bloques de color con el cierre redondo (lienzo de 108)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(s / 108.0, s / 108.0);
        g.setColor(Color.WHITE);
        g.fill(new java.awt.geom.RoundRectangle2D.Double(0, 0, 108, 108, 48, 48));
        java.awt.geom.Area body = new java.awt.geom.Area(new java.awt.geom.RoundRectangle2D.Double(32, 34, 44, 40, 16, 16));
        int[][] q = {{32, 34, 0x3B82F6}, {55, 34, 0xF2665A}, {32, 55, 0xF7B731}, {55, 55, 0x1AA37A}};
        for (int[] b : q) {
            java.awt.geom.Area a = new java.awt.geom.Area(new java.awt.geom.Rectangle2D.Double(b[0], b[1], b[0] == 32 ? 21 : 21, 19 + (b[1] == 34 ? 0 : 0)));
            a.intersect(body);
            g.setColor(new Color(b[2]));
            g.fill(a);
        }
        g.setColor(Color.WHITE);
        g.fill(new java.awt.geom.Ellipse2D.Double(47, 47, 14, 14));
        g.setColor(new Color(0x263238));
        g.fill(new java.awt.geom.Ellipse2D.Double(51.5, 51.5, 5, 5));
        g.dispose();
        return img;
    }
}
