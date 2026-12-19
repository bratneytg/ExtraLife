package com.extralife.server.system;

import com.extralife.server.activity.ActivityService;
import com.extralife.server.backup.SecondaryBackupService;
import com.extralife.server.integrity.IntegrityService;
import com.extralife.server.settings.SettingsService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** Tareas periódicas: verificación de integridad, copia secundaria y limpieza del historial. */
@Component
public class MaintenanceScheduler {

    private final SettingsService settings;
    private final IntegrityService integrity;
    private final SecondaryBackupService backup;
    private final ActivityService activity;

    public MaintenanceScheduler(SettingsService settings, IntegrityService integrity, SecondaryBackupService backup,
                                ActivityService activity) {
        this.settings = settings;
        this.integrity = integrity;
        this.backup = backup;
        this.activity = activity;
    }

    @Scheduled(fixedDelayString = "PT30M", initialDelayString = "PT10M")
    public void tick() {
        if (settings.getBool(SettingsService.INTEGRITY_ENABLED) && due(SettingsService.INTEGRITY_LAST_RUN,
                Duration.ofDays(Math.max(1, settings.getInt(SettingsService.INTEGRITY_INTERVAL_DAYS))))) {
            integrity.runAsync();
        }
        if (settings.getBool(SettingsService.BACKUP_ENABLED)
                && LocalDateTime.now().getHour() == settings.getInt(SettingsService.BACKUP_HOUR)
                && due(SettingsService.BACKUP_LAST_RUN, Duration.ofHours(20))) {
            backup.runAsync();
        }
        activity.prune(365);
    }

    private boolean due(String key, Duration every) {
        String last = settings.get(key);
        if (last == null || last.isBlank()) {
            return true;
        }
        try {
            return Instant.parse(last).plus(every).isBefore(Instant.now());
        } catch (Exception e) {
            return true;
        }
    }

    static ZoneId zone() {
        return ZoneId.systemDefault();
    }
}
