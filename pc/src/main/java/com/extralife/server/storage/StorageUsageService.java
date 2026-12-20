package com.extralife.server.storage;

import com.extralife.server.asset.AssetRepository;
import com.extralife.server.config.ExtraLifeProperties;
import com.extralife.server.settings.SettingsService;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cuánto ocupan en disco las copias de ExtraLife: el archivo principal (fotos, vídeos y manifiestos),
 * la caché de miniaturas del PC y la copia de seguridad secundaria. Recorrer carpetas grandes es lento,
 * así que el resultado se calcula en segundo plano y se guarda en caché.
 */
@Service
public class StorageUsageService {

    /** Ocupación de una carpeta y del disco en el que está. */
    public record Folder(String path, boolean exists, long files, long bytes, long diskTotal, long diskFree,
                         String diskName) {
    }

    public record Usage(Folder archive, long photoBytes, long videoBytes, long metadataBytes, long tempBytes,
                        long thumbCacheBytes, Folder backup, boolean backupSameDisk, long totalBytes,
                        String computedAt, boolean computing, String error) {
    }

    private static final long MAX_AGE_MS = 10 * 60_000L;

    private final SettingsService settings;
    private final ArchiveStorage storage;
    private final AssetRepository assets;
    private final ExtraLifeProperties props;
    private final AtomicBoolean computing = new AtomicBoolean();
    private volatile Usage last;
    private volatile long lastAt;

    public StorageUsageService(SettingsService settings, ArchiveStorage storage, AssetRepository assets,
                               ExtraLifeProperties props) {
        this.settings = settings;
        this.storage = storage;
        this.assets = assets;
        this.props = props;
    }

    /** Último resultado. Si es antiguo (o no hay), lanza un recálculo en segundo plano sin esperar. */
    public Usage current(Runnable asyncRefresh) {
        if (last == null || System.currentTimeMillis() - lastAt > MAX_AGE_MS) {
            asyncRefresh.run();
        }
        Usage u = last;
        if (u == null) {
            return new Usage(null, 0, 0, 0, 0, 0, null, false, 0, null, true, null);
        }
        return withComputing(u, computing.get());
    }

    @Async
    public void refreshAsync() {
        refresh();
    }

    @Scheduled(fixedDelayString = "PT15M", initialDelayString = "PT20S")
    public void scheduled() {
        refresh();
    }

    public Usage refresh() {
        if (!computing.compareAndSet(false, true)) {
            return last;
        }
        try {
            Path root = storage.root().toAbsolutePath().normalize();
            long[] meta = {0};
            long[] tmp = {0};
            Folder archive = walk(root, (file, size) -> {
                Path rel = root.relativize(file);
                String first = rel.getNameCount() > 0 ? rel.getName(0).toString() : "";
                if (first.equals(ArchiveStorage.TMP_DIR)) {
                    tmp[0] += size;
                    return;
                }
                for (Path part : rel) {
                    if (part.toString().equals(ArchiveStorage.META_DIR)) {
                        meta[0] += size;
                        return;
                    }
                }
                if (rel.getNameCount() == 1 && rel.toString().equals(ArchiveStorage.ROOT_DESCRIPTOR)) {
                    meta[0] += size;
                }
            });
            Map<String, Long> byType = assets.bytesByMediaType();
            long videos = byType.getOrDefault("video", 0L);
            long media = Math.max(0, archive.bytes() - meta[0] - tmp[0]);
            long photos = Math.max(0, media - videos);
            if (videos > media) {
                videos = media;
            }
            Folder thumbs = walk(Path.of(props.dataDir(), "thumbs"), null);

            String target = settings.get(SettingsService.BACKUP_TARGET);
            Folder backup = null;
            boolean sameDisk = false;
            if (target != null && !target.isBlank()) {
                Path t = Path.of(target).toAbsolutePath().normalize();
                backup = walk(t, null);
                sameDisk = Objects.equals(storeName(root), storeName(t)) && storeName(root) != null;
            }
            long total = archive.bytes() + thumbs.bytes() + (backup == null ? 0 : backup.bytes());
            last = new Usage(archive, photos, videos, meta[0], tmp[0], thumbs.bytes(), backup, sameDisk, total,
                    Instant.now().toString(), false, null);
        } catch (Exception e) {
            Usage prev = last;
            last = prev == null
                    ? new Usage(null, 0, 0, 0, 0, 0, null, false, 0, Instant.now().toString(), false, e.getMessage())
                    : new Usage(prev.archive(), prev.photoBytes(), prev.videoBytes(), prev.metadataBytes(),
                    prev.tempBytes(), prev.thumbCacheBytes(), prev.backup(), prev.backupSameDisk(), prev.totalBytes(),
                    prev.computedAt(), false, e.getMessage());
        } finally {
            lastAt = System.currentTimeMillis();
            computing.set(false);
        }
        return last;
    }

    interface FileSink {
        void accept(Path file, long size);
    }

    private Folder walk(Path dir, FileSink sink) throws IOException {
        Path d = dir.toAbsolutePath().normalize();
        long[] files = {0};
        long[] bytes = {0};
        boolean exists = Files.isDirectory(d);
        if (exists) {
            Files.walkFileTree(d, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile()) {
                        files[0]++;
                        bytes[0] += attrs.size();
                        if (sink != null) {
                            sink.accept(file, attrs.size());
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE; // sin permiso o en uso: se ignora
                }
            });
        }
        long total = 0;
        long free = 0;
        String name = null;
        FileStore store = store(d);
        if (store != null) {
            try {
                total = store.getTotalSpace();
                free = store.getUsableSpace();
                name = store.toString();
            } catch (IOException ignored) {
                // disco desconectado
            }
        }
        return new Folder(d.toString(), exists, files[0], bytes[0], total, free, name);
    }

    private static FileStore store(Path dir) {
        Path p = dir;
        while (p != null && !Files.exists(p)) {
            p = p.getParent();
        }
        if (p == null) {
            return null;
        }
        try {
            return Files.getFileStore(p);
        } catch (IOException e) {
            return null;
        }
    }

    private static String storeName(Path dir) {
        FileStore s = store(dir);
        return s == null ? null : s.toString();
    }

    private static Usage withComputing(Usage u, boolean c) {
        return new Usage(u.archive(), u.photoBytes(), u.videoBytes(), u.metadataBytes(), u.tempBytes(),
                u.thumbCacheBytes(), u.backup(), u.backupSameDisk(), u.totalBytes(), u.computedAt(), c, u.error());
    }
}
