package com.extralife.server.asset;

import com.extralife.server.common.ApiException;
import com.extralife.server.device.Device;
import com.extralife.server.device.DeviceAuthFilter;
import com.extralife.server.storage.ArchiveStorage;
import com.extralife.server.storage.Manifest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/assets")
@Tag(name = "Archivo", description = "Índice y descarga de originales del dispositivo")
public class AssetController {

    public record AssetPage(List<Asset> items, Long nextAfterId) {
    }

    public record LookupRequest(List<String> sha256) {
    }

    private final AssetRepository assets;
    private final ArchiveStorage storage;
    private final ThumbnailService thumbnails;

    public AssetController(AssetRepository assets, ArchiveStorage storage, ThumbnailService thumbnails) {
        this.assets = assets;
        this.storage = storage;
        this.thumbnails = thumbnails;
    }

    @GetMapping
    @Operation(summary = "Lista los archivos archivados de este dispositivo (paginado por id)")
    public AssetPage list(@RequestAttribute(DeviceAuthFilter.ATTR) Device device,
                          @RequestParam(required = false) String folder,
                          @RequestParam(required = false) Long from,
                          @RequestParam(required = false) Long to,
                          @RequestParam(required = false) Long afterId,
                          @RequestParam(defaultValue = "500") int limit) {
        List<Asset> items = assets.search(device.id(), folder, from, to, afterId, limit);
        Long next = items.size() == Math.max(1, Math.min(limit, 2000)) ? items.getLast().id() : null;
        return new AssetPage(items, next);
    }

    @GetMapping("/folders")
    @Operation(summary = "Carpetas archivadas con número de archivos y tamaño")
    public List<AssetRepository.FolderStat> folders(@RequestAttribute(DeviceAuthFilter.ATTR) Device device) {
        return assets.folders(device.id());
    }

    @PostMapping("/lookup")
    @Operation(summary = "Devuelve qué hashes ya están archivados para este dispositivo")
    public Map<String, List<String>> lookup(@RequestAttribute(DeviceAuthFilter.ATTR) Device device,
                                            @RequestBody LookupRequest req) {
        return Map.of("stored", assets.existingShas(device.id(), req.sha256() == null ? List.of() : req.sha256()));
    }

    @GetMapping("/{id}/manifest")
    @Operation(summary = "Manifiesto del archivo")
    public Manifest manifest(@RequestAttribute(DeviceAuthFilter.ATTR) Device device, @PathVariable long id) {
        Asset a = owned(device, id);
        return storage.readManifest(storage.resolveStored(a.storedRelPath()))
                .orElseThrow(() -> ApiException.notFound("Manifiesto"));
    }

    @GetMapping("/{id}/content")
    @Operation(summary = "Descarga el original byte a byte (admite Range para reanudar)")
    public ResponseEntity<Resource> content(@RequestAttribute(DeviceAuthFilter.ATTR) Device device,
                                            @PathVariable long id) {
        Asset a = owned(device, id);
        Path file = storage.resolveStored(a.storedRelPath());
        if (!Files.exists(file)) {
            throw ApiException.notFound("Archivo en disco");
        }
        MediaType type = a.mimeType() == null ? MediaType.APPLICATION_OCTET_STREAM : MediaType.parseMediaType(a.mimeType());
        return ResponseEntity.ok()
                .contentType(type)
                .header("X-Content-SHA256", a.sha256())
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .body(new FileSystemResource(file));
    }

    @GetMapping("/{id}/thumbnail")
    @Operation(summary = "Miniatura JPEG de 512 px (solo imágenes que el PC puede decodificar)")
    public ResponseEntity<Resource> thumbnail(@RequestAttribute(DeviceAuthFilter.ATTR) Device device,
                                              @PathVariable long id) throws java.io.IOException {
        Asset a = owned(device, id);
        return thumbnails.thumbnail(a)
                .<ResponseEntity<Resource>>map(p -> ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
                        .body(new FileSystemResource(p)))
                .orElseThrow(() -> ApiException.notFound("Miniatura"));
    }

    private Asset owned(Device device, long id) {
        Asset a = assets.findById(id).orElseThrow(() -> ApiException.notFound("Archivo"));
        if (!a.deviceId().equals(device.id())) {
            throw ApiException.notFound("Archivo");
        }
        return a;
    }
}
