package com.extralife.server.library;

import com.extralife.server.activity.ActivityService;
import com.extralife.server.asset.Asset;
import com.extralife.server.asset.AssetRepository;
import com.extralife.server.asset.ThumbnailService;
import com.extralife.server.common.ApiException;
import com.extralife.server.storage.ArchiveStorage;
import com.extralife.server.storage.DiskSpaceService;
import com.extralife.server.storage.Manifest;
import com.extralife.server.storage.PathSanitizer;
import com.extralife.server.upload.UploadService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Operaciones del panel sobre las fotos archivadas: abrir, mostrar en la carpeta, editar (siempre sobre una copia),
 * marcar favoritas, exportar y eliminar (a la Papelera de reciclaje de Windows, con su manifiesto, para que se pueda
 * deshacer desde la Papelera y «Reconstruir índice»).
 */
@Service
public class LibraryService {

    private static final Logger log = LoggerFactory.getLogger(LibraryService.class);

    public record Details(Asset asset, String path, boolean exists, String bucket, String volume, String deviceName) {
    }

    public record BatchResult(int ok, List<String> failed, String folder) {
    }

    private final AssetRepository assets;
    private final ArchiveStorage storage;
    private final ThumbnailService thumbnails;
    private final DiskSpaceService space;
    private final ActivityService activity;

    public LibraryService(AssetRepository assets, ArchiveStorage storage, ThumbnailService thumbnails,
                          DiskSpaceService space, ActivityService activity) {
        this.assets = assets;
        this.storage = storage;
        this.thumbnails = thumbnails;
        this.space = space;
        this.activity = activity;
    }

    public Asset get(long id) {
        return assets.findById(id).orElseThrow(() -> ApiException.notFound("Archivo"));
    }

    public Path file(Asset a) {
        return storage.resolveStored(a.storedRelPath());
    }

    public Details details(long id) {
        Asset a = get(id);
        Path f = file(a);
        Manifest m = storage.readManifest(f).orElse(null);
        return new Details(a, f.toString(), Files.isRegularFile(f), m == null ? null : m.bucketName(),
                m == null ? null : m.volume(), null);
    }

    // ------------------------------------------------------------------ Abrir

    /** Abre el original con la aplicación predeterminada de Windows (Fotos, reproductor…). */
    public void open(long id) throws IOException {
        Path f = existing(get(id));
        if (desktop(Desktop.Action.OPEN)) {
            Desktop.getDesktop().open(f.toFile());
        } else {
            shell("cmd.exe", "/c", "start", "\"\"", f.toString());
        }
    }

    public void reveal(long id) throws IOException {
        Path f = existing(get(id));
        new ProcessBuilder("explorer.exe", "/select,", f.toString()).start();
    }

    /**
     * Editar con una aplicación de Windows: se trabaja sobre una COPIA en la carpeta de ediciones, nunca sobre el
     * original archivado (cambiarlo rompería su SHA-256 y la verificación de integridad).
     */
    public Path editExternally(long id) throws IOException {
        Asset a = get(id);
        Path src = existing(a);
        Path dir = editsDir();
        Files.createDirectories(dir);
        String base = baseName(a.originalName());
        String ext = extension(a.originalName());
        Path copy = unique(dir, base + "_editar" + ext);
        Files.copy(src, copy, StandardCopyOption.COPY_ATTRIBUTES);
        copy.toFile().setWritable(true);
        if (desktop(Desktop.Action.EDIT)) {
            try {
                Desktop.getDesktop().edit(copy.toFile());
                return copy;
            } catch (IOException | UnsupportedOperationException e) {
                log.debug("Sin verbo «editar» para {}: se abre", copy);
            }
        }
        if (desktop(Desktop.Action.OPEN)) {
            Desktop.getDesktop().open(copy.toFile());
        } else {
            shell("cmd.exe", "/c", "start", "\"\"", copy.toString());
        }
        return copy;
    }

    /** Guarda la copia editada en el panel (JPEG) junto a las demás ediciones. */
    public Path saveEdited(long id, byte[] jpeg) throws IOException {
        if (jpeg == null || jpeg.length < 4 || (jpeg[0] & 0xFF) != 0xFF || (jpeg[1] & 0xFF) != 0xD8) {
            throw ApiException.badRequest("La imagen editada no es un JPEG válido");
        }
        Asset a = get(id);
        Path dir = editsDir();
        Files.createDirectories(dir);
        if (!space.check(dir, jpeg.length).allowed()) {
            throw ApiException.badRequest("No hay espacio suficiente en " + dir);
        }
        Path out = unique(dir, baseName(a.originalName()) + "_editada.jpg");
        Path tmp = dir.resolve("." + out.getFileName() + ".tmp");
        Files.write(tmp, jpeg);
        Files.move(tmp, out, StandardCopyOption.ATOMIC_MOVE);
        if (a.dateTaken() != null && a.dateTaken() > 0) {
            try {
                Files.setAttribute(out, "basic:creationTime", FileTime.fromMillis(a.dateTaken()));
            } catch (Exception ignored) {
                // no crítico
            }
        }
        activity.info(a.deviceId(), "EDIT", "Copia editada de " + a.originalName() + " guardada en " + out);
        return out;
    }

    public Path editsDir() {
        return Path.of(System.getProperty("user.home"), "Pictures", "ExtraLife ediciones");
    }

    public void openEditsFolder() throws IOException {
        Path dir = editsDir();
        Files.createDirectories(dir);
        new ProcessBuilder("explorer.exe", dir.toString()).start();
    }

    // ------------------------------------------------------------------ Favoritas

    public int setFavorite(List<Long> ids, boolean favorite) {
        int n = 0;
        for (long id : ids) {
            Asset a = assets.findById(id).orElse(null);
            if (a == null) {
                continue;
            }
            assets.setFavorite(id, favorite);
            Path f = file(a);
            storage.readManifest(f).ifPresent(m -> {
                try {
                    storage.writeManifest(f, new Manifest(m.format(), m.deviceId(), m.originalName(),
                            m.originalRelativePath(), m.storedName(), m.sha256(), m.size(), m.mimeType(), m.mediaType(),
                            m.dateTaken(), m.dateModified(), m.dateAdded(), m.width(), m.height(), m.orientation(),
                            favorite, m.mediaStoreId(), m.bucketName(), m.volume(), m.archivedAt()));
                } catch (IOException e) {
                    log.warn("No se pudo actualizar el manifiesto de {}: {}", f, e.getMessage());
                }
            });
            n++;
        }
        return n;
    }

    // ------------------------------------------------------------------ Exportar

    /** Copia los originales (sin modificar, con sus fechas) a una carpeta y la abre en el Explorador. */
    public BatchResult export(List<Long> ids, String targetDir) throws IOException {
        Path dir = targetDir == null || targetDir.isBlank()
                ? Path.of(System.getProperty("user.home"), "Pictures", "ExtraLife exportadas",
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss")))
                : Path.of(targetDir.trim());
        Path root = storage.root().toAbsolutePath().normalize();
        if (dir.toAbsolutePath().normalize().startsWith(root)) {
            throw ApiException.badRequest("La carpeta de destino no puede estar dentro del archivo");
        }
        List<Asset> list = new ArrayList<>();
        long bytes = 0;
        for (long id : ids) {
            Asset a = assets.findById(id).orElse(null);
            if (a != null) {
                list.add(a);
                bytes += a.size();
            }
        }
        DiskSpaceService.Check check = space.check(dir, bytes);
        if (!check.allowed()) {
            throw ApiException.badRequest("No hay espacio: hacen falta " + UploadService.human(bytes + check.marginBytes())
                    + " y hay " + UploadService.human(check.freeBytes()));
        }
        Files.createDirectories(dir);
        int ok = 0;
        List<String> failed = new ArrayList<>();
        for (Asset a : list) {
            try {
                Path target = unique(dir, PathSanitizer.sanitizeComponent(a.originalName()));
                Files.copy(existing(a), target, StandardCopyOption.COPY_ATTRIBUTES);
                ok++;
            } catch (Exception e) {
                failed.add(a.originalName() + ": " + e.getMessage());
            }
        }
        if (ok > 0) {
            new ProcessBuilder("explorer.exe", dir.toString()).start();
        }
        activity.info(null, "EXPORT", ok + " archivos exportados a " + dir);
        return new BatchResult(ok, failed, dir.toString());
    }

    // ------------------------------------------------------------------ Eliminar

    /**
     * Mueve cada archivo y su manifiesto a la Papelera de reciclaje y lo quita del índice.
     * Para deshacerlo: restaurar ambos desde la Papelera y pulsar «Reconstruir índice».
     */
    public BatchResult delete(List<Long> ids) {
        if (!desktop(Desktop.Action.MOVE_TO_TRASH)) {
            throw ApiException.badRequest("Windows no permite usar la Papelera desde ExtraLife: no se ha borrado nada");
        }
        int ok = 0;
        List<String> failed = new ArrayList<>();
        long bytes = 0;
        for (long id : ids) {
            Asset a = assets.findById(id).orElse(null);
            if (a == null) {
                continue;
            }
            Path f = file(a);
            try {
                if (Files.exists(f) && !Desktop.getDesktop().moveToTrash(f.toFile())) {
                    throw new IOException("Windows no lo movió a la Papelera (¿está abierto en otra aplicación?)");
                }
                Path manifest = storage.manifestPathFor(f);
                if (Files.exists(manifest) && !Desktop.getDesktop().moveToTrash(manifest.toFile())) {
                    log.warn("El manifiesto {} no se pudo mover a la Papelera; se borra", manifest);
                    Files.deleteIfExists(manifest);
                }
                assets.delete(id);
                thumbnails.evict(a.sha256());
                bytes += a.size();
                ok++;
            } catch (Exception e) {
                failed.add(a.originalName() + ": " + e.getMessage());
            }
        }
        if (ok > 0) {
            activity.warn(null, "DELETE", ok + " archivos movidos a la Papelera de reciclaje desde el panel ("
                    + UploadService.human(bytes) + ")");
        }
        return new BatchResult(ok, failed, null);
    }

    public Map<String, Object> summary(List<Long> ids) {
        long bytes = 0;
        int n = 0;
        for (long id : ids) {
            Asset a = assets.findById(id).orElse(null);
            if (a != null) {
                bytes += a.size();
                n++;
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("count", n);
        m.put("bytes", bytes);
        return m;
    }

    // ------------------------------------------------------------------ Utilidades

    private Path existing(Asset a) {
        Path f = file(a);
        if (!Files.isRegularFile(f)) {
            throw ApiException.badRequest("El archivo ya no está en el disco: " + f);
        }
        return f;
    }

    private static boolean desktop(Desktop.Action action) {
        try {
            return Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(action);
        } catch (Exception e) {
            return false;
        }
    }

    private static void shell(String... cmd) throws IOException {
        new ProcessBuilder(cmd).start();
    }

    private static String baseName(String name) {
        int dot = name.lastIndexOf('.');
        return PathSanitizer.sanitizeComponent(dot > 0 ? name.substring(0, dot) : name);
    }

    private static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot) : "";
    }

    private static Path unique(Path dir, String name) {
        Path p = dir.resolve(name);
        for (int n = 1; Files.exists(p); n++) {
            p = dir.resolve(PathSanitizer.withCounter(name, n));
        }
        return p;
    }
}
