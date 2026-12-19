package com.extralife.server.activity;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/** Historial de actividad visible en el panel (además del registro en archivo). */
@Service
public class ActivityService {

    private static final Logger log = LoggerFactory.getLogger(ActivityService.class);

    public record Entry(long id, String ts, String level, String deviceId, String type, String message) {
    }

    private final JdbcTemplate jdbc;

    public ActivityService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void info(String deviceId, String type, String message) {
        record("INFO", deviceId, type, message);
    }

    public void warn(String deviceId, String type, String message) {
        record("WARN", deviceId, type, message);
    }

    public void error(String deviceId, String type, String message) {
        record("ERROR", deviceId, type, message);
    }

    private void record(String level, String deviceId, String type, String message) {
        switch (level) {
            case "WARN" -> log.warn("[{}] {} {}", type, deviceId == null ? "-" : deviceId, message);
            case "ERROR" -> log.error("[{}] {} {}", type, deviceId == null ? "-" : deviceId, message);
            default -> log.info("[{}] {} {}", type, deviceId == null ? "-" : deviceId, message);
        }
        try {
            jdbc.update("INSERT INTO activity(ts, level, device_id, type, message) VALUES(?,?,?,?,?)",
                    Instant.now().toString(), level, deviceId, type, message);
        } catch (Exception e) {
            log.warn("No se pudo guardar la actividad: {}", e.toString());
        }
    }

    public List<Entry> recent(int limit) {
        return jdbc.query("SELECT * FROM activity ORDER BY id DESC LIMIT ?",
                (rs, i) -> new Entry(rs.getLong("id"), rs.getString("ts"), rs.getString("level"),
                        rs.getString("device_id"), rs.getString("type"), rs.getString("message")),
                Math.max(1, Math.min(limit, 1000)));
    }

    public void prune(int keepDays) {
        jdbc.update("DELETE FROM activity WHERE ts < ?", Instant.now().minusSeconds(keepDays * 86400L).toString());
    }
}
