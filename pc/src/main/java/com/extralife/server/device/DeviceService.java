package com.extralife.server.device;

import com.extralife.server.common.Hashing;
import com.extralife.server.storage.PathSanitizer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Dispositivos vinculados y sus tokens (solo se guarda el SHA-256 del token). */
@Service
public class DeviceService {

    private static final RowMapper<Device> MAPPER = (rs, i) -> new Device(
            rs.getString("id"), rs.getString("name"), rs.getString("model"), rs.getString("folder_name"),
            rs.getString("created_at"), rs.getString("last_seen_at"), rs.getInt("revoked") != 0,
            rs.getString("token_hash") != null);

    private final JdbcTemplate jdbc;
    private final Map<String, Long> lastSeenWrites = new ConcurrentHashMap<>();

    public DeviceService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Registration(Device device, String token) {
    }

    @Transactional
    public Registration register(String name, String model) {
        String id = UUID.randomUUID().toString().replace("-", "");
        String cleanName = name == null || name.isBlank() ? (model == null ? "Móvil" : model) : name.trim();
        String folder = uniqueFolderName(PathSanitizer.sanitizeComponent(cleanName + " (" + id.substring(0, 4) + ")"));
        String token = Hashing.randomToken(32);
        jdbc.update("INSERT INTO device(id, name, model, folder_name, token_hash, created_at) VALUES(?,?,?,?,?,?)",
                id, cleanName, model, folder, Hashing.sha256Hex(token), Instant.now().toString());
        return new Registration(find(id).orElseThrow(), token);
    }

    /** Inserta un dispositivo descubierto en el archivo (reconstrucción del índice), sin token. */
    public void upsertFromArchive(String id, String name, String model, String folderName, String createdAt) {
        int n = jdbc.update("UPDATE device SET folder_name = ? WHERE id = ?", folderName, id);
        if (n == 0) {
            jdbc.update("INSERT INTO device(id, name, model, folder_name, created_at) VALUES(?,?,?,?,?)",
                    id, name, model, uniqueFolderName(folderName), createdAt == null ? Instant.now().toString() : createdAt);
        }
    }

    /** Reasigna el token de {@code newDevice} al dispositivo antiguo y elimina el nuevo (recuperación). */
    @Transactional
    public Device adopt(Device newDevice, String oldDeviceId) {
        Device old = find(oldDeviceId).orElseThrow(() -> new IllegalArgumentException("Dispositivo antiguo no encontrado"));
        if (old.id().equals(newDevice.id())) {
            return old;
        }
        String tokenHash = jdbc.queryForObject("SELECT token_hash FROM device WHERE id = ?", String.class, newDevice.id());
        Integer assets = jdbc.queryForObject("SELECT COUNT(*) FROM asset WHERE device_id = ?", Integer.class, newDevice.id());
        if (assets != null && assets > 0) {
            throw new IllegalArgumentException("Este móvil ya tiene archivos propios; no puede adoptar otro dispositivo");
        }
        jdbc.update("DELETE FROM upload WHERE device_id = ?", newDevice.id());
        jdbc.update("UPDATE device SET token_hash = NULL WHERE id = ?", newDevice.id());
        jdbc.update("UPDATE device SET token_hash = ?, revoked = 0, model = COALESCE(?, model) WHERE id = ?",
                tokenHash, newDevice.model(), old.id());
        jdbc.update("UPDATE activity SET device_id = ? WHERE device_id = ?", old.id(), newDevice.id());
        jdbc.update("DELETE FROM device WHERE id = ?", newDevice.id());
        return find(old.id()).orElseThrow();
    }

    public Optional<Device> authenticate(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        List<Device> list = jdbc.query("SELECT * FROM device WHERE token_hash = ? AND revoked = 0",
                MAPPER, Hashing.sha256Hex(token));
        list.stream().findFirst().ifPresent(this::touch);
        return list.stream().findFirst();
    }

    private void touch(Device d) {
        long now = System.currentTimeMillis();
        Long last = lastSeenWrites.get(d.id());
        if (last == null || now - last > 60_000) {
            lastSeenWrites.put(d.id(), now);
            jdbc.update("UPDATE device SET last_seen_at = ? WHERE id = ?", Instant.now().toString(), d.id());
        }
    }

    public Optional<Device> find(String id) {
        return jdbc.query("SELECT * FROM device WHERE id = ?", MAPPER, id).stream().findFirst();
    }

    public List<Device> list() {
        return jdbc.query("SELECT * FROM device ORDER BY created_at", MAPPER);
    }

    public void revoke(String id) {
        jdbc.update("UPDATE device SET revoked = 1, token_hash = NULL WHERE id = ?", id);
    }

    public void rename(String id, String name) {
        jdbc.update("UPDATE device SET name = ? WHERE id = ?", name, id);
    }

    private String uniqueFolderName(String base) {
        String candidate = base;
        int i = 1;
        while (Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT COUNT(*) > 0 FROM device WHERE lower(folder_name) = lower(?)", Boolean.class, candidate))) {
            candidate = base + " " + (++i);
        }
        return candidate;
    }
}
