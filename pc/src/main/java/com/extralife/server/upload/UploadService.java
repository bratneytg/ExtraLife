package com.extralife.server.upload;

import com.extralife.server.activity.ActivityService;
import com.extralife.server.asset.Asset;
import com.extralife.server.asset.AssetRepository;
import com.extralife.server.common.ApiException;
import com.extralife.server.common.Hashing;
import com.extralife.server.device.Device;
import com.extralife.server.settings.SettingsService;
import com.extralife.server.storage.ArchiveStorage;
import com.extralife.server.storage.AssetMetadata;
import com.extralife.server.storage.DiskSpaceService;
import com.extralife.server.storage.Manifest;
import com.extralife.server.upload.UploadDtos.CompleteResponse;
import com.extralife.server.upload.UploadDtos.InitRequest;
import com.extralife.server.upload.UploadDtos.PreflightItem;
import com.extralife.server.upload.UploadDtos.PreflightResponse;
import com.extralife.server.upload.UploadDtos.UploadState;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Subidas por trozos, reanudables e idempotentes:
 * <ol>
 *   <li>{@link #init}: crea o reanuda la subida para (dispositivo, sha256).</li>
 *   <li>{@link #appendChunk}: escribe en el offset exacto; repetir un trozo ya recibido no tiene efecto.</li>
 *   <li>{@link #complete}: recalcula el SHA-256 completo y solo entonces archiva y confirma.</li>
 * </ol>
 */
@Service
public class UploadService {

    static final int MAX_CHUNK = 32 * 1024 * 1024;

    private final JdbcTemplate jdbc;
    private final AssetRepository assets;
    private final ArchiveStorage storage;
    private final DiskSpaceService space;
    private final SettingsService settings;
    private final ActivityService activity;
    private final ObjectMapper mapper;
    private final Map<String, Object> locks = new ConcurrentHashMap<>();

    public UploadService(JdbcTemplate jdbc, AssetRepository assets, ArchiveStorage storage, DiskSpaceService space,
                         SettingsService settings, ActivityService activity, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.assets = assets;
        this.storage = storage;
        this.space = space;
        this.settings = settings;
        this.activity = activity;
        this.mapper = mapper;
    }

    record Row(String id, String deviceId, String sha256, long size, long received, Path temp, String metadataJson,
               String status) {
    }

    public PreflightResponse preflight(Device device, List<PreflightItem> items) {
        Set<String> shas = new HashSet<>();
        long total = 0;
        for (PreflightItem i : items) {
            total += i.size();
            if (i.sha256() != null) {
                requireSha(i.sha256());
                shas.add(i.sha256());
            }
        }
        Set<String> existing = new HashSet<>(assets.existingShas(device.id(), shas));
        long toUpload = 0;
        Set<String> counted = new HashSet<>();
        for (PreflightItem i : items) {
            if (i.sha256() == null) {
                toUpload += i.size();
            } else if (!existing.contains(i.sha256()) && counted.add(i.sha256())) {
                long received = activeUpload(device.id(), i.sha256()).map(Row::received).orElse(0L);
                toUpload += Math.max(0, i.size() - received);
            }
        }
        DiskSpaceService.Check check = space.check(storage.root(), toUpload);
        String reason = null;
        boolean allowed = check.allowed();
        if (settings.getBool(SettingsService.RECEIVING_PAUSED)) {
            allowed = false;
            reason = "La recepción está en pausa en el PC";
        } else if (!allowed) {
            reason = "Espacio insuficiente en el PC: se necesitan " + human(toUpload + check.marginBytes())
                    + " (incluye margen de seguridad de " + human(check.marginBytes()) + ") y hay "
                    + human(check.freeBytes()) + " libres";
        }
        return new PreflightResponse(items.size(), total, List.copyOf(existing), toUpload, check.marginBytes(),
                check.freeBytes(), allowed, reason);
    }

    public UploadState init(Device device, InitRequest req) throws IOException {
        requireSha(req.sha256());
        if (settings.getBool(SettingsService.RECEIVING_PAUSED)) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAUSED", "La recepción está en pausa en el PC");
        }
        int chunk = settings.getInt(SettingsService.CHUNK_SIZE);
        var stored = assets.findByDeviceAndSha(device.id(), req.sha256());
        if (stored.isPresent()) {
            // Solo está «ya guardado» si el archivo sigue de verdad en el disco. Si falta (borrado o movido a mano),
            // se olvida el registro y se recibe de nuevo: así un original que aún está en el móvil se recupera.
            if (Files.isRegularFile(storage.resolveStored(stored.get().storedRelPath()))) {
                return new UploadState("ALREADY_STORED", null, req.size(), req.size(), chunk, stored.get().id());
            }
            activity.warn(device.id(), "MISSING", "Faltaba en el disco y se vuelve a recibir: " + stored.get().storedRelPath());
            assets.delete(stored.get().id());
        }
        synchronized (lockFor(device.id() + req.sha256())) {
            var active = activeUpload(device.id(), req.sha256());
            if (active.isPresent()) {
                Row r = active.get();
                long onDisk = Files.exists(r.temp()) ? Files.size(r.temp()) : 0;
                if (onDisk != r.received()) {
                    long fixed = Math.min(onDisk, r.received());
                    truncate(r.temp(), fixed);
                    updateReceived(r.id(), fixed);
                    r = new Row(r.id(), r.deviceId(), r.sha256(), r.size(), fixed, r.temp(), r.metadataJson(), r.status());
                }
                return new UploadState("UPLOADING", r.id(), r.size(), r.received(), chunk, null);
            }
            requireSpace(req.size());
            String id = UUID.randomUUID().toString();
            Path temp = storage.tempDir().resolve(id + ".part");
            Files.createFile(temp);
            String now = Instant.now().toString();
            jdbc.update("INSERT INTO upload(id, device_id, sha256, size, received_bytes, temp_file, metadata_json, status, "
                            + "created_at, updated_at) VALUES(?,?,?,?,0,?,?,'ACTIVE',?,?)",
                    id, device.id(), req.sha256(), req.size(), temp.toString(), toJson(req.metadata()), now, now);
            return new UploadState("UPLOADING", id, req.size(), 0, chunk, null);
        }
    }

    public UploadState state(Device device, String uploadId) {
        Row r = load(device, uploadId);
        return new UploadState(r.status().equals("ACTIVE") ? "UPLOADING" : r.status(), r.id(), r.size(), r.received(),
                settings.getInt(SettingsService.CHUNK_SIZE), null);
    }

    public UploadState appendChunk(Device device, String uploadId, long offset, long contentLength,
                                   String chunkSha256, InputStream body) throws IOException {
        synchronized (lockFor(uploadId)) {
            Row r = load(device, uploadId);
            if (!r.status().equals("ACTIVE")) {
                throw new ApiException(HttpStatus.CONFLICT, "NOT_ACTIVE", "La subida no está activa: " + r.status());
            }
            if (contentLength > MAX_CHUNK) {
                throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "CHUNK_TOO_LARGE", "Trozo demasiado grande");
            }
            if (offset > r.received() || offset < 0) {
                throw new ApiException(HttpStatus.CONFLICT, "OFFSET_MISMATCH",
                        "Offset incorrecto", Map.of("receivedBytes", r.received()));
            }
            if (contentLength >= 0 && offset + contentLength <= r.received()) {
                body.transferTo(java.io.OutputStream.nullOutputStream());
                return new UploadState("UPLOADING", r.id(), r.size(), r.received(),
                        settings.getInt(SettingsService.CHUNK_SIZE), null);
            }
            if (!space.check(storage.root(), Math.max(0, contentLength)).allowed()) {
                throw new ApiException(HttpStatus.INSUFFICIENT_STORAGE, "INSUFFICIENT_SPACE",
                        "Espacio insuficiente en el PC");
            }
            MessageDigest md = Hashing.sha256();
            long written = 0;
            try (FileChannel ch = FileChannel.open(r.temp(), StandardOpenOption.WRITE)) {
                ch.truncate(offset);
                ch.position(offset);
                byte[] buf = new byte[256 * 1024];
                int n;
                while ((n = body.read(buf)) > 0) {
                    if (offset + written + n > r.size()) {
                        ch.truncate(offset);
                        updateReceived(r.id(), offset);
                        throw new ApiException(HttpStatus.BAD_REQUEST, "TOO_MUCH_DATA",
                                "El trozo supera el tamaño declarado del archivo");
                    }
                    md.update(buf, 0, n);
                    ch.write(ByteBuffer.wrap(buf, 0, n));
                    written += n;
                }
                if (chunkSha256 != null && !chunkSha256.isBlank()
                        && !HexFormat.of().formatHex(md.digest()).equalsIgnoreCase(chunkSha256)) {
                    ch.truncate(offset);
                    updateReceived(r.id(), offset);
                    throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "CHUNK_HASH_MISMATCH",
                            "El hash del trozo no coincide", Map.of("receivedBytes", offset));
                }
            }
            long received = offset + written;
            updateReceived(r.id(), received);
            return new UploadState("UPLOADING", r.id(), r.size(), received,
                    settings.getInt(SettingsService.CHUNK_SIZE), null);
        }
    }

    public CompleteResponse complete(Device device, String uploadId) throws IOException {
        synchronized (lockFor(uploadId)) {
            Row r = load(device, uploadId);
            if (r.status().equals("DONE")) {
                Asset a = assets.findByDeviceAndSha(device.id(), r.sha256()).orElseThrow(() -> ApiException.notFound("Asset"));
                return new CompleteResponse("VERIFIED", a.id(), a.sha256(), a.storedRelPath(), true);
            }
            if (!r.status().equals("ACTIVE")) {
                throw new ApiException(HttpStatus.CONFLICT, "NOT_ACTIVE", "La subida no está activa: " + r.status());
            }
            long onDisk = Files.size(r.temp());
            if (onDisk != r.size()) {
                throw new ApiException(HttpStatus.CONFLICT, "INCOMPLETE", "Faltan datos",
                        Map.of("receivedBytes", onDisk));
            }
            try (FileChannel ch = FileChannel.open(r.temp(), StandardOpenOption.WRITE)) {
                ch.force(true);
            }
            String actual = Hashing.sha256Hex(r.temp());
            if (!actual.equals(r.sha256())) {
                Files.deleteIfExists(r.temp());
                setStatus(r.id(), "FAILED");
                activity.warn(device.id(), "UPLOAD_HASH_MISMATCH",
                        "Hash incorrecto para " + parse(r.metadataJson()).originalName() + "; se descarta");
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "HASH_MISMATCH",
                        "El SHA-256 recibido no coincide; reinicia la subida", Map.of("actualSha256", actual));
            }
            AssetMetadata meta = parse(r.metadataJson());
            ArchiveStorage.Stored stored = storage.store(device, r.temp(), r.sha256(), r.size(), meta);
            Manifest manifest = storage.readManifest(stored.file())
                    .orElse(Manifest.of(device.id(), stored.storedName(), r.sha256(), r.size(), meta, Instant.now().toString()));
            // Si era un duplicado de otro archivo, el índice guarda los metadatos del móvil.
            if (stored.duplicate()) {
                manifest = Manifest.of(device.id(), stored.storedName(), r.sha256(), r.size(), meta, Instant.now().toString());
            }
            long assetId = assets.insert(device.id(), manifest, stored.storedRelPath());
            setStatus(r.id(), "DONE");
            activity.info(device.id(), "ARCHIVED", meta.relativePathOrDefault() + meta.originalName()
                    + " (" + human(r.size()) + ")" + (stored.duplicate() ? " — ya existía" : ""));
            return new CompleteResponse("VERIFIED", assetId, r.sha256(), stored.storedRelPath(), stored.duplicate());
        }
    }

    /** Limpia subidas abandonadas hace más de 7 días. */
    @Scheduled(fixedDelayString = "PT6H", initialDelayString = "PT5M")
    public void cleanupStale() {
        String limit = Instant.now().minus(7, ChronoUnit.DAYS).toString();
        List<Row> stale = jdbc.query("SELECT * FROM upload WHERE status <> 'DONE' AND updated_at < ?", this::map, limit);
        for (Row r : stale) {
            try {
                Files.deleteIfExists(r.temp());
            } catch (IOException ignored) {
                // se reintenta en la siguiente pasada
            }
            jdbc.update("DELETE FROM upload WHERE id = ?", r.id());
        }
        jdbc.update("DELETE FROM upload WHERE status = 'DONE' AND updated_at < ?", limit);
    }

    public long activeCount() {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM upload WHERE status = 'ACTIVE'", Long.class);
        return n == null ? 0 : n;
    }

    private java.util.Optional<Row> activeUpload(String deviceId, String sha) {
        return jdbc.query("SELECT * FROM upload WHERE device_id = ? AND sha256 = ? AND status = 'ACTIVE' "
                + "ORDER BY created_at DESC LIMIT 1", this::map, deviceId, sha).stream().findFirst();
    }

    private Row load(Device device, String id) {
        return jdbc.query("SELECT * FROM upload WHERE id = ? AND device_id = ?", this::map, id, device.id())
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Subida"));
    }

    private Row map(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Row(rs.getString("id"), rs.getString("device_id"), rs.getString("sha256"), rs.getLong("size"),
                rs.getLong("received_bytes"), Path.of(rs.getString("temp_file")), rs.getString("metadata_json"),
                rs.getString("status"));
    }

    private void updateReceived(String id, long received) {
        jdbc.update("UPDATE upload SET received_bytes = ?, updated_at = ? WHERE id = ?", received, Instant.now().toString(), id);
    }

    private void setStatus(String id, String status) {
        jdbc.update("UPDATE upload SET status = ?, updated_at = ? WHERE id = ?", status, Instant.now().toString(), id);
    }

    private void requireSpace(long bytes) {
        DiskSpaceService.Check c = space.check(storage.root(), bytes);
        if (!c.allowed()) {
            throw new ApiException(HttpStatus.INSUFFICIENT_STORAGE, "INSUFFICIENT_SPACE",
                    "Espacio insuficiente en el PC (" + human(c.freeBytes()) + " libres, se necesitan "
                            + human(bytes + c.marginBytes()) + ")",
                    Map.of("freeBytes", c.freeBytes(), "requiredBytes", bytes + c.marginBytes()));
        }
    }

    private static void requireSha(String sha) {
        if (!Hashing.isSha256Hex(sha)) {
            throw ApiException.badRequest("sha256 debe ser hexadecimal en minúsculas de 64 caracteres");
        }
    }

    private static void truncate(Path p, long size) throws IOException {
        if (!Files.exists(p)) {
            Files.createFile(p);
            return;
        }
        try (FileChannel ch = FileChannel.open(p, StandardOpenOption.WRITE)) {
            ch.truncate(size);
        }
    }

    private Object lockFor(String key) {
        return locks.computeIfAbsent(key, k -> new Object());
    }

    private String toJson(AssetMetadata m) {
        try {
            return mapper.writeValueAsString(m);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private AssetMetadata parse(String json) {
        try {
            return mapper.readValue(json, AssetMetadata.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String human(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        String[] u = {"KB", "MB", "GB", "TB"};
        double v = bytes;
        int i = -1;
        while (v >= 1024 && i < u.length - 1) {
            v /= 1024;
            i++;
        }
        return String.format(java.util.Locale.forLanguageTag("es"), "%.1f %s", v, u[i]);
    }
}
