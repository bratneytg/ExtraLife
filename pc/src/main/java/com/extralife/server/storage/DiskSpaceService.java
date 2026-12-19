package com.extralife.server.storage;

import com.extralife.server.settings.SettingsService;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Comprobaciones de espacio. Regla: libre ≥ bytes necesarios + margen,
 * con margen = max(mínimo libre configurado, % de la selección).
 */
@Service
public class DiskSpaceService {

    public record Space(long total, long free) {
    }

    public record Check(long requiredBytes, long marginBytes, long freeBytes, boolean allowed) {
    }

    private final SettingsService settings;

    public DiskSpaceService(SettingsService settings) {
        this.settings = settings;
    }

    public Space spaceOf(Path dir) {
        try {
            Path existing = dir.toAbsolutePath();
            while (existing != null && !Files.exists(existing)) {
                existing = existing.getParent();
            }
            if (existing == null) {
                return new Space(0, 0);
            }
            FileStore store = Files.getFileStore(existing);
            return new Space(store.getTotalSpace(), store.getUsableSpace());
        } catch (IOException e) {
            return new Space(0, 0);
        }
    }

    public long margin(long bytes) {
        long min = settings.getLong(SettingsService.MIN_FREE_BYTES);
        long pct = bytes * settings.getInt(SettingsService.MARGIN_PERCENT) / 100;
        return Math.max(min, pct);
    }

    public Check check(Path dir, long bytesNeeded) {
        long margin = margin(bytesNeeded);
        long free = spaceOf(dir).free();
        return new Check(bytesNeeded, margin, free, free >= bytesNeeded + margin);
    }
}
