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
import java.awt.Desktop;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.RenderingHints;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;
import java.net.URI;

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
            MenuItem quit = new MenuItem("Salir");
            quit.addActionListener(e -> {
                SystemTray.getSystemTray().remove(icon);
                new Thread(() -> System.exit(org.springframework.boot.SpringApplication.exit(context))).start();
            });
            menu.add(open);
            menu.add(pair);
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
        try {
            String url = "http://127.0.0.1:" + props.adminPort() + "/" + fragment;
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
            } else {
                new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
            }
        } catch (Exception e) {
            log.warn("No se pudo abrir el navegador: {}", e.getMessage());
        }
    }

    static Image drawIcon() {
        int s = 64;
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        var g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0x00, 0x67, 0xC0));
        g.fillRoundRect(2, 2, s - 4, s - 4, 18, 18);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(4f));
        g.drawRoundRect(14, 20, 36, 26, 8, 8);
        g.fillOval(26, 26, 12, 12);
        g.setFont(new Font("Segoe UI", Font.BOLD, 14));
        g.drawString("+", 46, 18);
        g.dispose();
        return img;
    }
}
