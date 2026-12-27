package com.extralife.server.library;

import com.extralife.server.asset.Asset;
import com.extralife.server.asset.AssetRepository;
import com.extralife.server.asset.ThumbnailService;
import com.extralife.server.common.ApiException;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Biblioteca del panel local: buscar, ordenar y administrar las fotos archivadas. Solo en 127.0.0.1. */
@RestController
@RequestMapping("/admin/api/library")
@Tag(name = "Panel: biblioteca")
public class LibraryController {

    public record Ids(List<Long> ids, Boolean favorite, String target) {
        List<Long> list() {
            if (ids == null || ids.isEmpty()) {
                throw ApiException.badRequest("No hay nada seleccionado");
            }
            if (ids.size() > 50_000) {
                throw ApiException.badRequest("Demasiados elementos de una vez");
            }
            return ids;
        }
    }

    private final AssetRepository assets;
    private final LibraryService library;
    private final ThumbnailService thumbnails;

    public LibraryController(AssetRepository assets, LibraryService library, ThumbnailService thumbnails) {
        this.assets = assets;
        this.library = library;
        this.thumbnails = thumbnails;
    }

    @GetMapping
    public AssetRepository.LibraryPage list(@RequestParam(required = false) String deviceId,
                                            @RequestParam(required = false) String folder,
                                            @RequestParam(required = false) String type,
                                            @RequestParam(required = false) String q,
                                            @RequestParam(required = false) Long from,
                                            @RequestParam(required = false) Long to,
                                            @RequestParam(required = false) Boolean favorite,
                                            @RequestParam(required = false) List<Long> people,
                                            @RequestParam(defaultValue = "taken") String sort,
                                            @RequestParam(defaultValue = "desc") String order,
                                            @RequestParam(defaultValue = "0") int offset,
                                            @RequestParam(defaultValue = "200") int limit) {
        return assets.library(new AssetRepository.LibraryQuery(deviceId, folder, type, q, from, to, favorite, people, sort,
                !"asc".equalsIgnoreCase(order), offset, limit));
    }

    @GetMapping("/{id}")
    public LibraryService.Details details(@PathVariable long id) {
        return library.details(id);
    }

    @GetMapping("/{id}/thumbnail")
    public ResponseEntity<Resource> thumbnail(@PathVariable long id) throws IOException {
        Asset a = library.get(id);
        return thumbnails.thumbnail(a)
                .<ResponseEntity<Resource>>map(p -> ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
                        .cacheControl(CacheControl.maxAge(30, TimeUnit.DAYS).cachePrivate())
                        .body(new FileSystemResource(p)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** Fotograma de un vídeo capturado por el panel (la primera vez que se muestra), para usarlo como miniatura. */
    @PostMapping(value = "/{id}/thumbnail", consumes = MediaType.IMAGE_JPEG_VALUE)
    public ResponseEntity<Void> videoFrame(@PathVariable long id, @org.springframework.web.bind.annotation.RequestBody byte[] jpeg)
            throws IOException {
        if (jpeg.length > 2 * 1024 * 1024) {
            return ResponseEntity.badRequest().build();
        }
        thumbnails.storeVideoFrame(library.get(id), jpeg);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/open")
    public Map<String, Object> open(@PathVariable long id) throws IOException {
        library.open(id);
        return Map.of("ok", true);
    }

    @PostMapping("/{id}/reveal")
    public Map<String, Object> reveal(@PathVariable long id) throws IOException {
        library.reveal(id);
        return Map.of("ok", true);
    }

    @PostMapping("/{id}/edit-external")
    public Map<String, Object> editExternal(@PathVariable long id) throws IOException {
        return Map.of("ok", true, "path", library.editExternally(id).toString());
    }

    @PostMapping(value = "/{id}/edited", consumes = MediaType.IMAGE_JPEG_VALUE)
    public Map<String, Object> saveEdited(@PathVariable long id, @RequestBody byte[] jpeg) throws IOException {
        return Map.of("ok", true, "path", library.saveEdited(id, jpeg).toString());
    }

    @PostMapping("/edits/open")
    public Map<String, Object> openEdits() throws IOException {
        library.openEditsFolder();
        return Map.of("ok", true, "path", library.editsDir().toString());
    }

    @PostMapping("/favorite")
    public Map<String, Object> favorite(@RequestBody Ids body) {
        return Map.of("updated", library.setFavorite(body.list(), !Boolean.FALSE.equals(body.favorite())));
    }

    @PostMapping("/summary")
    public Map<String, Object> summary(@RequestBody Ids body) {
        return library.summary(body.list());
    }

    @PostMapping("/export")
    public LibraryService.BatchResult export(@RequestBody Ids body) throws IOException {
        return library.export(body.list(), body.target());
    }

    @PostMapping("/delete")
    public LibraryService.BatchResult delete(@RequestBody Ids body) {
        return library.delete(body.list());
    }
}
