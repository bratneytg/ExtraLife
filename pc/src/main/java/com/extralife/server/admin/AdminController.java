package com.extralife.server.admin;

import com.extralife.server.activity.ActivityService;
import com.extralife.server.asset.Asset;
import com.extralife.server.asset.AssetRepository;
import com.extralife.server.backup.SecondaryBackupService;
import com.extralife.server.common.ApiException;
import com.extralife.server.config.ExtraLifeProperties;
import com.extralife.server.device.Device;
import com.extralife.server.device.DeviceService;
import com.extralife.server.integrity.IntegrityService;
import com.extralife.server.net.NetworkService;
import com.extralife.server.net.TailscaleService;
import com.extralife.server.pairing.MobileController;
import com.extralife.server.pairing.PairingService;
import com.extralife.server.recovery.IndexRebuildService;
import com.extralife.server.settings.SettingsService;
import com.extralife.server.storage.ArchiveStorage;
import com.extralife.server.storage.DiskSpaceService;
import com.extralife.server.storage.StorageUsageService;
import com.extralife.server.system.AutostartService;
import com.extralife.server.system.LogExportService;
import com.extralife.server.upload.UploadService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** API del panel local (solo accesible por 127.0.0.1:8080). */
@RestController
@RequestMapping("/admin/api")
@Tag(name = "Panel de administración (solo local)")
public class AdminController {

    private final SettingsService settings;
    private final DeviceService devices;
    private final AssetRepository assets;
    private final ArchiveStorage storage;
    private final DiskSpaceService space;
    private final PairingService pairing;
    private final ActivityService activity;
    private final IntegrityService integrity;
    private final SecondaryBackupService backup;
    private final IndexRebuildService rebuild;
    private final TailscaleService tailscale;
    private final NetworkService network;
    private final AutostartService autostart;
    private final LogExportService logs;
    private final UploadService uploads;
    private final ExtraLifeProperties props;
    private final StorageUsageService usage;

    public AdminController(SettingsService settings, DeviceService devices, AssetRepository assets,
                           ArchiveStorage storage, DiskSpaceService space, PairingService pairing,
                           ActivityService activity, IntegrityService integrity, SecondaryBackupService backup,
                           IndexRebuildService rebuild, TailscaleService tailscale, NetworkService network,
                           AutostartService autostart, LogExportService logs, UploadService uploads,
                           ExtraLifeProperties props, StorageUsageService usage) {
        this.settings = settings;
        this.devices = devices;
        this.assets = assets;
        this.storage = storage;
        this.space = space;
        this.pairing = pairing;
        this.activity = activity;
        this.integrity = integrity;
        this.backup = backup;
        this.rebuild = rebuild;
        this.tailscale = tailscale;
        this.network = network;
        this.autostart = autostart;
        this.logs = logs;
        this.uploads = uploads;
        this.props = props;
        this.usage = usage;
    }

    public record DeviceView(String id, String name, String model, String folderName, String createdAt,
                             String lastSeenAt, boolean revoked, boolean hasToken, long assets, long bytes,
                             boolean online) {
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        Path root = storage.root();
        DiskSpaceService.Space s = space.spaceOf(root);
        m.put("version", MobileController.VERSION);
        m.put("serverId", settings.serverId());
        m.put("serverName", settings.get(SettingsService.SERVER_NAME));
        m.put("root", root.toString());
        m.put("rootExists", Files.isDirectory(root));
        m.put("diskTotal", s.total());
        m.put("diskFree", s.free());
        m.put("archiveBytes", assets.totalBytes());
        m.put("archiveCount", assets.count());
        m.put("minFreeBytes", settings.getLong(SettingsService.MIN_FREE_BYTES));
        m.put("activeUploads", uploads.activeCount());
        m.put("receivingPaused", settings.getBool(SettingsService.RECEIVING_PAUSED));
        m.put("devices", deviceViews());
        m.put("tlsFingerprint", props.fingerprint());
        m.put("integrity", integrity.status());
        m.put("backup", backup.status());
        m.put("integrityLastRun", settings.get(SettingsService.INTEGRITY_LAST_RUN));
        m.put("backupLastRun", settings.get(SettingsService.BACKUP_LAST_RUN));
        m.put("storage", usage.current(usage::refreshAsync));
        return m;
    }

    /** Espacio que ocupan las copias (archivo principal, miniaturas y copia secundaria). */
    @GetMapping("/storage")
    public StorageUsageService.Usage storageUsage() {
        return usage.current(usage::refreshAsync);
    }

    @PostMapping("/storage/refresh")
    public Map<String, Object> refreshStorageUsage() {
        usage.refreshAsync();
        return Map.of("started", true);
    }

    @GetMapping("/devices")
    public List<DeviceView> deviceViews() {
        Instant onlineLimit = Instant.now().minusSeconds(300);
        return devices.list().stream().map(d -> new DeviceView(d.id(), d.name(), d.model(), d.folderName(),
                d.createdAt(), d.lastSeenAt(), d.revoked(), d.hasToken(), assets.countByDevice(d.id()),
                assets.bytesByDevice(d.id()),
                d.lastSeenAt() != null && Instant.parse(d.lastSeenAt()).isAfter(onlineLimit))).toList();
    }

    @PostMapping("/devices/{id}/revoke")
    public Map<String, Object> revoke(@PathVariable String id) {
        Device d = devices.find(id).orElseThrow(() -> ApiException.notFound("Dispositivo"));
        devices.revoke(id);
        activity.warn(id, "REVOKED", "Acceso revocado para " + d.name());
        return Map.of("ok", true);
    }

    @PutMapping("/devices/{id}/name")
    public Map<String, Object> rename(@PathVariable String id, @RequestBody Map<String, String> body) {
        String name = body.getOrDefault("name", "").trim();
        if (name.isEmpty()) {
            throw ApiException.badRequest("Nombre vacío");
        }
        devices.rename(id, name);
        return Map.of("ok", true);
    }

    // ---- Emparejamiento ----

    @PostMapping("/pairing")
    public Map<String, Object> openPairing() {
        PairingService.Session s = pairing.open();
        return pairingView(s);
    }

    @GetMapping("/pairing")
    public Map<String, Object> pairingStatus() {
        PairingService.Session s = pairing.current();
        return s == null ? Map.of("open", false) : pairingView(s);
    }

    @DeleteMapping("/pairing")
    public Map<String, Object> closePairing() {
        pairing.close();
        return Map.of("open", false);
    }

    @GetMapping(value = "/pairing/qr.png", produces = MediaType.IMAGE_PNG_VALUE)
    public ResponseEntity<byte[]> qr() {
        PairingService.Session s = pairing.current();
        if (s == null) {
            throw ApiException.notFound("Ventana de emparejamiento");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(pairing.qrPng(s.qrText(), 360));
    }

    private Map<String, Object> pairingView(PairingService.Session s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("open", true);
        m.put("expiresAt", s.expiresAt().toString());
        m.put("endpoints", s.payload().get("e"));
        m.put("qrText", s.qrText());
        return m;
    }

    // ---- Actividad y registros ----

    @GetMapping("/activity")
    public List<ActivityService.Entry> activity(@RequestParam(defaultValue = "100") int limit) {
        return activity.recent(limit);
    }

    @GetMapping("/logs/export")
    public void exportLogs(HttpServletResponse res) throws IOException {
        res.setContentType("application/zip");
        res.setHeader("Content-Disposition", "attachment; filename=\"extralife-registros-"
                + java.time.LocalDate.now() + ".zip\"");
        logs.writeZip(res.getOutputStream());
    }

    // ---- Ajustes ----

    @GetMapping("/settings")
    public Map<String, Object> getSettings() {
        Map<String, Object> m = new LinkedHashMap<>(settings.editable());
        m.put("autostart", autostart.isEnabled());
        m.put("autostartSupported", autostart.supported());
        m.put("dataDir", props.dataDir());
        return m;
    }

    @PutMapping("/settings")
    public Map<String, Object> putSettings(@RequestBody Map<String, String> body) throws IOException {
        String oldRoot = storage.root().toString();
        for (Map.Entry<String, String> e : body.entrySet()) {
            if (!SettingsService.EDITABLE.contains(e.getKey())) {
                continue;
            }
            String v = e.getValue() == null ? "" : e.getValue().trim();
            validate(e.getKey(), v);
            settings.put(e.getKey(), v);
        }
        if (!storage.root().toString().equals(oldRoot)) {
            storage.ensureRoot();
            activity.info(null, "SETTINGS", "Directorio raíz cambiado a " + storage.root());
            rebuild.rebuild();
        }
        return getSettings();
    }

    private void validate(String key, String v) {
        switch (key) {
            case SettingsService.ARCHIVE_ROOT -> {
                Path p = Path.of(v);
                if (!p.isAbsolute()) {
                    throw ApiException.badRequest("El directorio raíz debe ser una ruta absoluta (p. ej. C:\\ExtraLife\\Archivo)");
                }
                if (p.normalize().startsWith(Path.of(props.dataDir()))) {
                    throw ApiException.badRequest("No uses el directorio de datos de la aplicación como archivo");
                }
            }
            case SettingsService.MIN_FREE_BYTES, SettingsService.CHUNK_SIZE, SettingsService.MARGIN_PERCENT,
                 SettingsService.INTEGRITY_INTERVAL_DAYS, SettingsService.BACKUP_HOUR -> {
                long n;
                try {
                    n = Long.parseLong(v);
                } catch (NumberFormatException ex) {
                    throw ApiException.badRequest(key + " debe ser un número");
                }
                if (n < 0 || (key.equals(SettingsService.CHUNK_SIZE) && (n < 256 * 1024 || n > 16 * 1024 * 1024))
                        || (key.equals(SettingsService.BACKUP_HOUR) && n > 23)) {
                    throw ApiException.badRequest(key + " fuera de rango");
                }
            }
            default -> {
                // texto libre o booleano
            }
        }
    }

    @PutMapping("/autostart")
    public Map<String, Object> setAutostart(@RequestBody Map<String, Boolean> body) {
        autostart.setEnabled(Boolean.TRUE.equals(body.get("enabled")));
        return Map.of("enabled", autostart.isEnabled());
    }

    // ---- Archivo ----

    @GetMapping("/folders")
    public List<AssetRepository.FolderStat> folders(@RequestParam(required = false) String deviceId) {
        return assets.folders(deviceId);
    }

    @GetMapping("/assets")
    public List<Asset> assets(@RequestParam(required = false) String deviceId,
                              @RequestParam(required = false) String folder,
                              @RequestParam(required = false) Long afterId,
                              @RequestParam(defaultValue = "120") int limit) {
        return assets.search(deviceId, folder, null, null, afterId, limit);
    }

    @GetMapping("/assets/{id}/content")
    public ResponseEntity<Resource> assetContent(@PathVariable long id) {
        Asset a = assets.findById(id).orElseThrow(() -> ApiException.notFound("Archivo"));
        Path file = storage.resolveStored(a.storedRelPath());
        MediaType type = a.mimeType() == null ? MediaType.APPLICATION_OCTET_STREAM : MediaType.parseMediaType(a.mimeType());
        return ResponseEntity.ok().contentType(type)
                .cacheControl(CacheControl.maxAge(7, TimeUnit.DAYS).cachePrivate())
                .body(new FileSystemResource(file));
    }

    @PostMapping("/open-folder")
    public Map<String, Object> openFolder(@RequestBody(required = false) Map<String, String> body) throws IOException {
        Path target = storage.ensureRoot();
        if (body != null && body.get("assetId") != null) {
            Asset a = assets.findById(Long.parseLong(body.get("assetId"))).orElseThrow(() -> ApiException.notFound("Archivo"));
            new ProcessBuilder("explorer.exe", "/select,", storage.resolveStored(a.storedRelPath()).toString()).start();
            return Map.of("ok", true);
        }
        new ProcessBuilder("explorer.exe", target.toString()).start();
        return Map.of("ok", true);
    }

    @PostMapping("/index/rebuild")
    public IndexRebuildService.Result rebuildIndex() throws IOException {
        return rebuild.rebuild();
    }

    @PostMapping("/integrity/run")
    public Map<String, Object> runIntegrity() {
        if (!integrity.isRunning()) {
            integrity.runAsync();
        }
        return Map.of("started", true);
    }

    @GetMapping("/integrity")
    public IntegrityService.Status integrityStatus() {
        return integrity.status();
    }

    @PostMapping("/backup/run")
    public Map<String, Object> runBackup() {
        backup.runAsync();
        return Map.of("started", true);
    }

    @GetMapping("/backup")
    public SecondaryBackupService.Status backupStatus() {
        return backup.status();
    }

    // ---- Red / Tailscale ----

    @GetMapping("/network")
    public Map<String, Object> network() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("lan", network.lanAddresses());
        m.put("tailscale", tailscale.status());
        m.put("funnelEnabled", tailscale.funnelEnabled());
        m.put("funnelUrl", tailscale.funnelUrl());
        m.put("endpoints", network.endpoints());
        m.put("apiPort", 8443);
        return m;
    }

    @PostMapping("/funnel")
    public TailscaleService.CommandResult funnel(@RequestBody Map<String, Boolean> body) {
        return Boolean.TRUE.equals(body.get("enabled")) ? tailscale.enableFunnel() : tailscale.disableFunnel();
    }

    @GetMapping("/funnel")
    public TailscaleService.CommandResult funnelStatus() {
        return tailscale.funnelStatus();
    }
}
