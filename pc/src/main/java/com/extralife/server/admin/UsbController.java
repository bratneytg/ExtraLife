package com.extralife.server.admin;

import com.extralife.server.net.UsbBridgeService;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Estado de la conexión por cable USB (solo panel local). */
@RestController
@RequestMapping("/admin/api/usb")
@Tag(name = "Panel de administración (solo local)")
public class UsbController {

    private final UsbBridgeService usb;

    public UsbController(UsbBridgeService usb) {
        this.usb = usb;
    }

    @GetMapping
    public Map<String, Object> status() {
        return usb.view();
    }

    @PostMapping("/refresh")
    public Map<String, Object> refresh() {
        usb.refresh();
        return usb.view();
    }
}
