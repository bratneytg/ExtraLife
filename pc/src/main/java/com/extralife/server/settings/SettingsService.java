package com.extralife.server.settings;

import com.extralife.server.config.ExtraLifeProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.net.InetAddress;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Ajustes editables desde el panel, persistidos en SQLite (tabla setting). */
@Service
public class SettingsService {

    public static final String ARCHIVE_ROOT = "archive.root";
    public static final String MIN_FREE_BYTES = "space.minFreeBytes";
    public static final String MARGIN_PERCENT = "space.marginPercent";
    public static final String CHUNK_SIZE = "upload.chunkSize";
    public static final String INTEGRITY_ENABLED = "integrity.enabled";
    public static final String INTEGRITY_INTERVAL_DAYS = "integrity.intervalDays";
    public static final String INTEGRITY_LAST_RUN = "integrity.lastRun";
    public static final String BACKUP_ENABLED = "backup.enabled";
    public static final String BACKUP_TARGET = "backup.target";
    public static final String BACKUP_HOUR = "backup.hour";
    public static final String BACKUP_LAST_RUN = "backup.lastRun";
    public static final String FUNNEL_ENABLED = "funnel.enabled";
    public static final String SERVER_ID = "server.id";
    public static final String SERVER_NAME = "server.name";
    public static final String LANGUAGE = "ui.language";
    public static final String RECEIVING_PAUSED = "upload.paused";
    public static final String USB_ENABLED = "usb.enabled";
    public static final String USB_ADB_PATH = "usb.adbPath";

    /** Ajustes que el panel puede leer y modificar (el resto son internos). */
    public static final List<String> EDITABLE = List.of(
            ARCHIVE_ROOT, MIN_FREE_BYTES, MARGIN_PERCENT, CHUNK_SIZE,
            INTEGRITY_ENABLED, INTEGRITY_INTERVAL_DAYS,
            BACKUP_ENABLED, BACKUP_TARGET, BACKUP_HOUR,
            SERVER_NAME, LANGUAGE, RECEIVING_PAUSED, USB_ENABLED, USB_ADB_PATH);

    private final JdbcTemplate jdbc;
    private final ExtraLifeProperties props;
    private final Map<String, String> cache = new ConcurrentHashMap<>();

    public SettingsService(JdbcTemplate jdbc, ExtraLifeProperties props) {
        this.jdbc = jdbc;
        this.props = props;
    }

    public Map<String, String> defaults() {
        Map<String, String> d = new LinkedHashMap<>();
        d.put(ARCHIVE_ROOT, props.defaultRoot());
        d.put(MIN_FREE_BYTES, String.valueOf(2L * 1024 * 1024 * 1024));
        d.put(MARGIN_PERCENT, "5");
        d.put(CHUNK_SIZE, String.valueOf(4 * 1024 * 1024));
        d.put(INTEGRITY_ENABLED, "true");
        d.put(INTEGRITY_INTERVAL_DAYS, "7");
        d.put(BACKUP_ENABLED, "false");
        d.put(BACKUP_TARGET, "");
        d.put(BACKUP_HOUR, "3");
        d.put(SERVER_NAME, hostName());
        d.put(LANGUAGE, "es");
        d.put(RECEIVING_PAUSED, "false");
        d.put(FUNNEL_ENABLED, "false");
        d.put(USB_ENABLED, "true");
        d.put(USB_ADB_PATH, "");
        d.put("people.enabled", "false");
        return d;
    }

    public String get(String key) {
        String cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        List<String> v = jdbc.queryForList("SELECT value FROM setting WHERE key = ?", String.class, key);
        String value = v.isEmpty() || v.getFirst() == null ? defaults().get(key) : v.getFirst();
        if (value != null) {
            cache.put(key, value);
        }
        return value;
    }

    public void put(String key, String value) {
        jdbc.update("INSERT INTO setting(key, value) VALUES(?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value",
                key, value);
        if (value == null) {
            cache.remove(key);
        } else {
            cache.put(key, value);
        }
    }

    public long getLong(String key) {
        return Long.parseLong(get(key).trim());
    }

    public int getInt(String key) {
        return Integer.parseInt(get(key).trim());
    }

    public boolean getBool(String key) {
        return Boolean.parseBoolean(get(key));
    }

    public Path archiveRoot() {
        return Path.of(get(ARCHIVE_ROOT)).toAbsolutePath().normalize();
    }

    public synchronized String serverId() {
        String id = get(SERVER_ID);
        if (id == null || id.isBlank()) {
            id = UUID.randomUUID().toString();
            put(SERVER_ID, id);
        }
        return id;
    }

    public Map<String, String> editable() {
        Map<String, String> m = new LinkedHashMap<>();
        for (String k : EDITABLE) {
            m.put(k, get(k));
        }
        return m;
    }

    private static String hostName() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            return "PC";
        }
    }
}
