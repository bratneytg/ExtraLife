package com.extralife.server.recovery;

import com.extralife.server.activity.ActivityService;
import com.extralife.server.asset.AssetRepository;
import com.extralife.server.common.ApiException;
import com.extralife.server.device.Device;
import com.extralife.server.device.DeviceAuthFilter;
import com.extralife.server.device.DeviceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Recuperación tras desastre: un móvil recién vinculado puede adoptar la identidad (y el archivo)
 * de un dispositivo anterior para restaurar sus fotos.
 */
@RestController
@RequestMapping("/api/v1/recovery")
@Tag(name = "Recuperación")
public class RecoveryController {

    public record ArchivedDevice(String deviceId, String name, String model, String folderName, long assets,
                                 long bytes, boolean current) {
    }

    public record AdoptRequest(@NotBlank String deviceId) {
    }

    private final DeviceService devices;
    private final AssetRepository assets;
    private final ActivityService activity;

    public RecoveryController(DeviceService devices, AssetRepository assets, ActivityService activity) {
        this.devices = devices;
        this.assets = assets;
        this.activity = activity;
    }

    @GetMapping("/devices")
    @Operation(summary = "Dispositivos presentes en el archivo del PC")
    public List<ArchivedDevice> list(@RequestAttribute(DeviceAuthFilter.ATTR) Device me) {
        return devices.list().stream()
                .map(d -> new ArchivedDevice(d.id(), d.name(), d.model(), d.folderName(), assets.countByDevice(d.id()),
                        assets.bytesByDevice(d.id()), d.id().equals(me.id())))
                .toList();
    }

    @PostMapping("/adopt")
    @Operation(summary = "Este móvil pasa a ser el dispositivo indicado (su token anterior queda revocado)")
    public Device adopt(@RequestAttribute(DeviceAuthFilter.ATTR) Device me, @RequestBody AdoptRequest req) {
        try {
            Device d = devices.adopt(me, req.deviceId());
            activity.info(d.id(), "ADOPTED", "Un móvil reinstalado ha adoptado el dispositivo " + d.name());
            return d;
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.CONFLICT, "ADOPT_FAILED", e.getMessage());
        }
    }
}
