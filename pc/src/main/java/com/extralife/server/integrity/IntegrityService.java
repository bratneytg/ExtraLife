package com.extralife.server.integrity;

import com.extralife.server.activity.ActivityService;
import com.extralife.server.asset.AssetRepository;
import com.extralife.server.common.Hashing;
import com.extralife.server.settings.SettingsService;
import com.extralife.server.storage.ArchiveStorage;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Verificación de integridad: recalcula el SHA-256 de cada archivo y lo compara con el índice. */
@Service
public class IntegrityService {

    public record Status(boolean running, long checked, long total, long ok, long missing, long corrupt,
                         String startedAt, String finishedAt, List<String> problems) {
    }

    private final AssetRepository assets;
    private final ArchiveStorage storage;
    private final SettingsService settings;
    private final ActivityService activity;
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile Status status = new Status(false, 0, 0, 0, 0, 0, null, null, List.of());

    public IntegrityService(AssetRepository assets, ArchiveStorage storage, SettingsService settings,
                            ActivityService activity) {
        this.assets = assets;
        this.storage = storage;
        this.settings = settings;
        this.activity = activity;
    }

    public Status status() {
        return status;
    }

    public boolean isRunning() {
        return running.get();
    }

    @Async
    public void runAsync() {
        run();
    }

    public Status run() {
        if (!running.compareAndSet(false, true)) {
            return status;
        }
        String started = Instant.now().toString();
        long total = assets.count();
        long[] c = new long[4]; // checked, ok, missing, corrupt
        List<String> problems = new ArrayList<>();
        try {
            status = new Status(true, 0, total, 0, 0, 0, started, null, List.of());
            assets.forEach(a -> {
                String now = Instant.now().toString();
                try {
                    Path file = storage.resolveStored(a.storedRelPath());
                    if (!Files.exists(file)) {
                        c[2]++;
                        assets.markVerified(a.id(), "MISSING", now);
                        addProblem(problems, "Falta: " + a.storedRelPath());
                    } else if (Files.size(file) != a.size() || !Hashing.sha256Hex(file).equals(a.sha256())) {
                        c[3]++;
                        assets.markVerified(a.id(), "CORRUPT", now);
                        addProblem(problems, "Dañado: " + a.storedRelPath());
                    } else {
                        c[1]++;
                        assets.markVerified(a.id(), "OK", now);
                    }
                } catch (Exception e) {
                    c[3]++;
                    addProblem(problems, "Error en " + a.storedRelPath() + ": " + e.getMessage());
                }
                c[0]++;
                if (c[0] % 25 == 0) {
                    status = new Status(true, c[0], total, c[1], c[2], c[3], started, null, List.copyOf(problems));
                }
            });
            settings.put(SettingsService.INTEGRITY_LAST_RUN, Instant.now().toString());
            String msg = "Verificación completada: " + c[1] + " correctos, " + c[2] + " ausentes, " + c[3] + " dañados";
            if (c[2] + c[3] > 0) {
                activity.warn(null, "INTEGRITY", msg);
            } else {
                activity.info(null, "INTEGRITY", msg);
            }
        } finally {
            status = new Status(false, c[0], total, c[1], c[2], c[3], started, Instant.now().toString(),
                    List.copyOf(problems));
            running.set(false);
        }
        return status;
    }

    private static void addProblem(List<String> problems, String p) {
        if (problems.size() < 200) {
            problems.add(p);
        }
    }
}
