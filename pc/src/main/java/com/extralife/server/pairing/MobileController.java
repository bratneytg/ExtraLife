package com.extralife.server.pairing;

import com.extralife.server.asset.AssetRepository;
import com.extralife.server.device.Device;
import com.extralife.server.device.DeviceAuthFilter;
import com.extralife.server.settings.SettingsService;
import com.extralife.server.storage.ArchiveStorage;
import com.extralife.server.storage.DiskSpaceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Servidor y emparejamiento")
public class MobileController {

    public static final String VERSION = "0.1.0";

    public record PairRequest(@NotBlank String code, String deviceName, String model) {
    }

    public record ServerInfo(String serverId, String serverName, String version, String deviceId, String deviceName,
                             long freeBytes, long totalBytes, long minFreeBytes, int chunkSize,
                             long deviceAssets, long deviceBytes, boolean receivingPaused) {
    }

    private final PairingService pairing;
    private final SettingsService settings;
    private final DiskSpaceService space;
    private final ArchiveStorage storage;
    private final AssetRepository assets;

    public MobileController(PairingService pairing, SettingsService settings, DiskSpaceService space,
                            ArchiveStorage storage, AssetRepository assets) {
        this.pairing = pairing;
        this.settings = settings;
        this.space = space;
        this.storage = storage;
        this.assets = assets;
    }

    @GetMapping("/ping")
    @Operation(summary = "Comprobación de conectividad (sin autenticación)")
    public Map<String, Object> ping() {
        return Map.of("app", "extralife", "serverId", settings.serverId(), "version", VERSION);
    }

    @PostMapping("/pair")
    @Operation(summary = "Vincula un móvil con el código del QR (ventana de 5 min abierta en el PC)")
    public PairingService.PairResult pair(@Valid @RequestBody PairRequest req) {
        return pairing.pair(req.code(), req.deviceName(), req.model());
    }

    @GetMapping("/server/info")
    @Operation(summary = "Estado del servidor y espacio disponible")
    public ServerInfo info(@RequestAttribute(DeviceAuthFilter.ATTR) Device device) {
        DiskSpaceService.Space s = space.spaceOf(storage.root());
        return new ServerInfo(settings.serverId(), settings.get(SettingsService.SERVER_NAME), VERSION, device.id(),
                device.name(), s.free(), s.total(), settings.getLong(SettingsService.MIN_FREE_BYTES),
                settings.getInt(SettingsService.CHUNK_SIZE), assets.countByDevice(device.id()),
                assets.bytesByDevice(device.id()), settings.getBool(SettingsService.RECEIVING_PAUSED));
    }
}
