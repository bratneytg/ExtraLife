package com.extralife.server.backup;

import com.extralife.server.activity.ActivityService;
import com.extralife.server.settings.SettingsService;
import com.extralife.server.storage.ArchiveStorage;
import com.extralife.server.storage.DiskSpaceService;
import com.extralife.server.storage.StorageUsageService;
import com.extralife.server.upload.UploadService;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Copia secundaria incremental (espejo sin borrados) del directorio de archivo hacia un disco externo
 * o carpeta. Copia archivos y manifiestos conservando las fechas. Comprueba el espacio antes de empezar.
 */
@Service
public class SecondaryBackupService {

    public record Status(boolean running, String target, long filesToCopy, long bytesToCopy, long filesCopied,
                         long bytesCopied, String startedAt, String finishedAt, String error) {
    }

    private final SettingsService settings;
    private final ArchiveStorage storage;
    private final DiskSpaceService space;
    private final ActivityService activity;
    private final StorageUsageService usage;
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile Status status = new Status(false, null, 0, 0, 0, 0, null, null, null);

    public SecondaryBackupService(SettingsService settings, ArchiveStorage storage, DiskSpaceService space,
                                  ActivityService activity, StorageUsageService usage) {
        this.settings = settings;
        this.storage = storage;
        this.space = space;
        this.activity = activity;
        this.usage = usage;
    }

    public Status status() {
        return status;
    }

    @Async
    public void runAsync() {
        run();
    }

    public Status run() {
        String targetSetting = settings.get(SettingsService.BACKUP_TARGET);
        if (targetSetting == null || targetSetting.isBlank()) {
            status = new Status(false, null, 0, 0, 0, 0, null, Instant.now().toString(), "No hay destino configurado");
            return status;
        }
        if (!running.compareAndSet(false, true)) {
            return status;
        }
        String started = Instant.now().toString();
        Path source = storage.root();
        Path target = Path.of(targetSetting).toAbsolutePath().normalize();
        try {
            if (target.startsWith(source) || source.startsWith(target)) {
                throw new IOException("El destino no puede estar dentro del archivo (ni al revés)");
            }
            if (!Files.isDirectory(source)) {
                throw new IOException("El archivo principal no existe todavía");
            }
            List<Path> pending = new ArrayList<>();
            long[] bytes = {0};
            Files.walkFileTree(source, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    return dir.getFileName() != null && dir.getFileName().toString().equals(ArchiveStorage.TMP_DIR)
                            ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Path dest = target.resolve(source.relativize(file).toString());
                    if (!Files.exists(dest) || Files.size(dest) != attrs.size()
                            || !Files.getLastModifiedTime(dest).equals(attrs.lastModifiedTime())) {
                        pending.add(file);
                        bytes[0] += attrs.size();
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
            DiskSpaceService.Check check = space.check(target, bytes[0]);
            if (!check.allowed()) {
                throw new IOException("Espacio insuficiente en el destino: se necesitan "
                        + UploadService.human(bytes[0] + check.marginBytes()) + " y hay "
                        + UploadService.human(check.freeBytes()));
            }
            long copied = 0;
            long copiedBytes = 0;
            for (Path file : pending) {
                Path dest = target.resolve(source.relativize(file).toString());
                Files.createDirectories(dest.getParent());
                Path tmp = dest.resolveSibling(dest.getFileName() + ".extralife-copy");
                Files.copy(file, tmp, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
                copied++;
                copiedBytes += Files.size(dest);
                status = new Status(true, target.toString(), pending.size(), bytes[0], copied, copiedBytes, started,
                        null, null);
            }
            settings.put(SettingsService.BACKUP_LAST_RUN, Instant.now().toString());
            status = new Status(false, target.toString(), pending.size(), bytes[0], copied, copiedBytes, started,
                    Instant.now().toString(), null);
            activity.info(null, "BACKUP", "Copia secundaria completada en " + target + ": " + copied
                    + " archivos (" + UploadService.human(copiedBytes) + ")");
        } catch (Exception e) {
            status = new Status(false, target.toString(), status.filesToCopy(), status.bytesToCopy(),
                    status.filesCopied(), status.bytesCopied(), started, Instant.now().toString(), e.getMessage());
            activity.error(null, "BACKUP", "Copia secundaria fallida: " + e.getMessage());
        } finally {
            running.set(false);
        }
        usage.refresh(); // la copia ha cambiado lo que ocupa
        return status;
    }
}
