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

    /** Versión simplificada del icono (baúl artístico) dibujada en Java2D para la bandeja. */
    static Image drawIcon() {
        int s = 64;
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        var g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new java.awt.GradientPaint(0, 0, new Color(0x1A1048), s, s, new Color(0xE0337E)));
        g.fillRoundRect(0, 0, s, s, 18, 18);
        // tapa abierta
        g.setPaint(new java.awt.GradientPaint(0, 10, new Color(0xFFA552), 0, 26, new Color(0xD45A26)));
        g.fillRoundRect(11, 12, 42, 16, 14, 14);
        // foto
        g.setColor(Color.WHITE);
        g.fillRoundRect(22, 16, 18, 18, 3, 3);
        g.setColor(new Color(0x3B7BFF));
        g.fillRect(24, 18, 14, 10);
        // cuerpo
        g.setPaint(new java.awt.GradientPaint(0, 30, new Color(0xFF8A3D), 0, 56, new Color(0xB8441F)));
        g.fillRoundRect(10, 30, 44, 26, 10, 10);
        g.setColor(new Color(0xFFC940));
        g.fillRect(10, 30, 44, 4);
        g.fillRect(17, 30, 4, 26);
        g.fillRect(43, 30, 4, 26);
        g.fillOval(26, 37, 12, 12);
        g.setColor(new Color(0x5A1E0C));
        g.fillOval(30, 40, 4, 4);
        g.setStroke(new BasicStroke(2f));
        g.drawLine(32, 43, 32, 46);
        g.dispose();
        return img;
    }
}
