package com.extralife.server.storage;

import com.extralife.server.common.Hashing;
import com.extralife.server.device.Device;
import com.extralife.server.settings.SettingsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Escribe y lee el directorio de archivo autodescriptivo:
 * <pre>
 * raíz/extralife-root.json
 * raíz/&lt;dispositivo&gt;/.extralife/device.json
 * raíz/&lt;dispositivo&gt;/DCIM/Camera/foto.jpg
 * raíz/&lt;dispositivo&gt;/DCIM/Camera/.extralife/foto.jpg.json
 * </pre>
 */
@Component
public class ArchiveStorage {

    public static final String META_DIR = ".extralife";
    public static final String ROOT_DESCRIPTOR = "extralife-root.json";
    public static final String DEVICE_DESCRIPTOR = "device.json";
    public static final String TMP_DIR = ".extralife-tmp";

    private static final Logger log = LoggerFactory.getLogger(ArchiveStorage.class);

    private final SettingsService settings;
    private final ObjectMapper json;

    public ArchiveStorage(SettingsService settings, ObjectMapper mapper) {
        this.settings = settings;
        this.json = mapper.copy().enable(SerializationFeature.INDENT_OUTPUT);
    }

    public record Stored(Path file, String storedRelPath, String storedName, boolean duplicate) {
    }

    public Path root() {
        return settings.archiveRoot();
    }

    public Path ensureRoot() throws IOException {
        Path root = root();
        Files.createDirectories(root);
        Path descriptor = root.resolve(ROOT_DESCRIPTOR);
        if (!Files.exists(descriptor)) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("format", "extralife.root/1");
            d.put("serverId", settings.serverId());
            d.put("createdAt", Instant.now().toString());
            d.put("description", "Archivo de ExtraLife. Cada carpeta de primer nivel es un dispositivo. "
                    + "Junto a cada archivo, en la subcarpeta .extralife, hay un manifiesto JSON con sus metadatos.");
            writeJsonAtomic(descriptor, d);
        }
        return root;
    }

    public Path tempDir() throws IOException {
        Path tmp = ensureRoot().resolve(TMP_DIR);
        Files.createDirectories(tmp);
        hide(tmp);
        return tmp;
    }

    public Path deviceDir(Device device) throws IOException {
        Path dir = ensureRoot().resolve(device.folderName());
        Path meta = dir.resolve(META_DIR);
        Files.createDirectories(meta);
        hide(meta);
        Path descriptor = meta.resolve(DEVICE_DESCRIPTOR);
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("format", "extralife.device/1");
        d.put("deviceId", device.id());
        d.put("name", device.name());
        d.put("model", device.model());
        d.put("folderName", device.folderName());
        d.put("createdAt", device.createdAt());
        writeJsonAtomic(descriptor, d);
        return dir;
    }

    /**
     * Mueve el archivo temporal (ya verificado) a su sitio definitivo, sin modificar sus bytes.
     * Gestiona colisiones: mismo nombre y mismo hash → duplicado; distinto hash → «nombre (n).ext».
     */
    public Stored store(Device device, Path verifiedTemp, String sha256, long size, AssetMetadata meta)
            throws IOException {
        Path deviceDir = deviceDir(device);
        Path dir = deviceDir;
        for (String part : PathSanitizer.sanitizeRelativePath(meta.relativePathOrDefault())) {
            dir = dir.resolve(part);
        }
        Files.createDirectories(dir);
        String baseName = PathSanitizer.sanitizeComponent(meta.originalName());
        String name = baseName;
        for (int n = 1; ; n++) {
            Path target = dir.resolve(name);
            if (!Files.exists(target)) {
                moveAtomic(verifiedTemp, target);
                applyTimes(target, meta);
                Manifest manifest = Manifest.of(device.id(), name, sha256, size, meta, Instant.now().toString());
                writeManifest(target, manifest);
                return new Stored(target, relative(deviceDir.getParent(), target), name, false);
            }
            if (Files.size(target) == size && sha256.equals(knownHash(target))) {
                Files.deleteIfExists(verifiedTemp);
                if (readManifest(target).isEmpty()) {
                    writeManifest(target, Manifest.of(device.id(), name, sha256, size, meta, Instant.now().toString()));
                }
                return new Stored(target, relative(deviceDir.getParent(), target), name, true);
            }
            name = PathSanitizer.withCounter(baseName, n);
        }
    }

    private String knownHash(Path file) throws IOException {
        Optional<Manifest> m = readManifest(file);
        if (m.isPresent() && m.get().sha256() != null) {
            return m.get().sha256();
        }
        return Hashing.sha256Hex(file);
    }

    public Path manifestPathFor(Path file) {
        return file.getParent().resolve(META_DIR).resolve(file.getFileName().toString() + ".json");
    }

    public void writeManifest(Path file, Manifest manifest) throws IOException {
        Path meta = file.getParent().resolve(META_DIR);
        Files.createDirectories(meta);
        hide(meta);
        writeJsonAtomic(manifestPathFor(file), manifest);
    }

    private final java.util.concurrent.locks.ReentrantLock manifestLock = new java.util.concurrent.locks.ReentrantLock();

    /** Lee, modifica y guarda un manifiesto sin que otro cambio simultáneo se pierda. No escribe si no cambia nada. */
    public void updateManifest(Path file, java.util.function.UnaryOperator<Manifest> change) throws IOException {
        manifestLock.lock();
        try {
            Optional<Manifest> old = readManifest(file);
            if (old.isPresent()) {
                Manifest updated = change.apply(old.get());
                if (!updated.equals(old.get())) {
                    writeManifest(file, updated);
                }
            }
        } finally {
            manifestLock.unlock();
        }
    }

    public Optional<Manifest> readManifest(Path file) {
        Path p = manifestPathFor(file);
        if (!Files.exists(p)) {
            return Optional.empty();
        }
        try {
            return Optional.of(json.readValue(p.toFile(), Manifest.class));
        } catch (IOException e) {
            log.warn("Manifiesto ilegible {}: {}", p, e.getMessage());
            return Optional.empty();
        }
    }

    public Manifest parseManifest(Path manifestFile) throws IOException {
        return json.readValue(manifestFile.toFile(), Manifest.class);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> readJsonMap(Path file) throws IOException {
        return json.readValue(file.toFile(), Map.class);
    }

    public Path resolveStored(String storedRelPath) {
        Path p = root().resolve(storedRelPath).normalize();
        if (!p.startsWith(root())) {
            throw new IllegalArgumentException("Ruta fuera del archivo");
        }
        return p;
    }

    public static String relative(Path base, Path file) {
        return base.relativize(file).toString().replace('\\', '/');
    }

    /** Fecha de modificación = DATE_MODIFIED de MediaStore; fecha de creación = fecha de captura. */
    public static void applyTimes(Path file, AssetMetadata meta) {
        try {
            FileTime modified = meta.dateModified() != null && meta.dateModified() > 0
                    ? FileTime.fromMillis(meta.dateModified() * 1000) : null;
            FileTime created = meta.dateTaken() != null && meta.dateTaken() > 0
                    ? FileTime.fromMillis(meta.dateTaken()) : modified;
            Files.getFileAttributeView(file, BasicFileAttributeView.class).setTimes(modified, null, created);
        } catch (Exception e) {
            log.debug("No se pudieron fijar las fechas de {}: {}", file, e.getMessage());
        }
    }

    private void writeJsonAtomic(Path target, Object value) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        json.writeValue(tmp.toFile(), value);
        moveAtomic(tmp, target);
    }

    private static void moveAtomic(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static void hide(Path p) {
        try {
            Files.setAttribute(p, "dos:hidden", true);
        } catch (Exception ignored) {
            // No es Windows o no se puede: no es crítico.
        }
    }

    /** Lista las carpetas de dispositivo con su device.json. */
    public List<Path> deviceDescriptors() throws IOException {
        Path root = root();
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        List<Path> out = new java.util.ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(root, Files::isDirectory)) {
            for (Path dir : ds) {
                Path d = dir.resolve(META_DIR).resolve(DEVICE_DESCRIPTOR);
                if (Files.exists(d)) {
                    out.add(d);
                }
            }
        }
        return out;
    }
}
