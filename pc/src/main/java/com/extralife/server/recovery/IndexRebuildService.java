package com.extralife.server.recovery;

import com.extralife.server.activity.ActivityService;
import com.extralife.server.asset.AssetRepository;
import com.extralife.server.device.DeviceService;
import com.extralife.server.storage.ArchiveStorage;
import com.extralife.server.storage.Manifest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Reconstruye el índice (SQLite) leyendo únicamente el directorio de archivo:
 * device.json de cada dispositivo y el manifiesto junto a cada archivo.
 */
@Service
public class IndexRebuildService {

    private static final Logger log = LoggerFactory.getLogger(IndexRebuildService.class);

    public record Result(int devices, int assets, int orphans, int errors) {
    }

    private final ArchiveStorage storage;
    private final AssetRepository assets;
    private final DeviceService devices;
    private final ActivityService activity;
    private final AtomicBoolean running = new AtomicBoolean();

    public IndexRebuildService(ArchiveStorage storage, AssetRepository assets, DeviceService devices,
                               ActivityService activity) {
        this.storage = storage;
        this.assets = assets;
        this.devices = devices;
        this.activity = activity;
    }

    /** Si la BD está vacía pero el directorio tiene contenido (recuperación), se reconstruye solo. */
    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        try {
            if (assets.count() == 0 && !storage.deviceDescriptors().isEmpty()) {
                log.info("Índice vacío y archivo con contenido: reconstruyendo desde manifiestos");
                rebuild();
            }
        } catch (Exception e) {
            log.warn("No se pudo comprobar el archivo al arrancar: {}", e.toString());
        }
    }

    public boolean isRunning() {
        return running.get();
    }

    public Result rebuild() throws IOException {
        if (!running.compareAndSet(false, true)) {
            throw new IllegalStateException("Ya hay una reconstrucción en curso");
        }
        try {
            Path root = storage.root();
            if (!Files.isDirectory(root)) {
                return new Result(0, 0, 0, 0);
            }
            assets.deleteAll();
            int devs = 0;
            int[] counters = new int[3]; // assets, orphans, errors
            for (Path descriptor : storage.deviceDescriptors()) {
                Map<String, Object> d = storage.readJsonMap(descriptor);
                String deviceId = String.valueOf(d.get("deviceId"));
                Path deviceDir = descriptor.getParent().getParent();
                String folder = deviceDir.getFileName().toString();
                devices.upsertFromArchive(deviceId, String.valueOf(d.getOrDefault("name", folder)),
                        (String) d.get("model"), folder, (String) d.get("createdAt"));
                devs++;
                Files.walkFileTree(deviceDir, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (!file.getParent().getFileName().toString().equals(ArchiveStorage.META_DIR)
                                || !file.getFileName().toString().endsWith(".json")
                                || file.getFileName().toString().equals(ArchiveStorage.DEVICE_DESCRIPTOR)) {
                            return FileVisitResult.CONTINUE;
                        }
                        try {
                            Manifest m = storage.parseManifest(file);
                            if (!Manifest.FORMAT.equals(m.format())) {
                                return FileVisitResult.CONTINUE;
                            }
                            String storedName = file.getFileName().toString();
                            storedName = storedName.substring(0, storedName.length() - ".json".length());
                            Path data = file.getParent().getParent().resolve(storedName);
                            if (!Files.exists(data)) {
                                counters[1]++;
                                return FileVisitResult.CONTINUE;
                            }
                            assets.insert(deviceId, m, ArchiveStorage.relative(root, data));
                            counters[0]++;
                        } catch (Exception e) {
                            counters[2]++;
                            log.warn("Manifiesto no válido {}: {}", file, e.getMessage());
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
            }
            Result r = new Result(devs, counters[0], counters[1], counters[2]);
            activity.info(null, "INDEX_REBUILD", "Índice reconstruido: " + r.devices() + " dispositivos, "
                    + r.assets() + " archivos, " + r.orphans() + " manifiestos sin archivo, " + r.errors() + " errores");
            return r;
        } finally {
            running.set(false);
        }
    }
}
