package com.extralife.server.people;

import com.extralife.server.common.ApiException;
import com.extralife.server.device.Device;
import com.extralife.server.device.DeviceAuthFilter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Personas: panel completo en /admin/api/people y consulta desde el móvil en /api/v1/people (solo sus propias fotos). */
@RestController
@Tag(name = "Personas", description = "Fotos por personas (rostros analizados en este PC)")
public class PeopleController {

    public record PeopleResponse(PeopleService.Status status, List<PeopleService.Person> people) {
    }

    public record PersonChange(String name, Boolean hidden) {
    }

    public record NameBody(String name) {
    }

    public record MergeBody(List<Long> ids, Long into) {
    }

    public record IdBody(Long id) {
    }

    public record AssetsBody(List<Long> assetIds) {
    }

    public record EnabledBody(boolean enabled) {
    }

    private final PeopleService people;

    public PeopleController(PeopleService people) {
        this.people = people;
    }

    // ---------------------------------------------------------------- móvil

    @GetMapping("/api/v1/people")
    @Operation(summary = "Personas que salen en las fotos de este dispositivo")
    public PeopleResponse devicePeople(@RequestAttribute(DeviceAuthFilter.ATTR) Device device) {
        return new PeopleResponse(people.status(), people.list(device.id(), false));
    }

    @GetMapping("/api/v1/people/{id}/face")
    @Operation(summary = "Recorte JPEG de la cara de una persona")
    public ResponseEntity<Resource> deviceFace(@RequestAttribute(DeviceAuthFilter.ATTR) Device device, @PathVariable long id)
            throws IOException {
        return jpeg(people.cover(id, device.id()), false);
    }

    @GetMapping("/api/v1/people/{id}/assets")
    @Operation(summary = "Ids de las fotos de este dispositivo donde sale una persona, de la más reciente a la más antigua")
    public Map<String, List<Long>> deviceAssets(@RequestAttribute(DeviceAuthFilter.ATTR) Device device, @PathVariable long id) {
        people.person(id, device.id());
        return Map.of("assetIds", people.photosWith(List.of(id), device.id()));
    }

    @PutMapping("/api/v1/people/{id}")
    @Operation(summary = "Pone nombre a una persona; si el nombre ya existe, se unen")
    public PeopleService.Person deviceRename(@RequestAttribute(DeviceAuthFilter.ATTR) Device device, @PathVariable long id,
                                             @RequestBody NameBody body) {
        people.person(id, device.id());
        if (body.name() == null || body.name().isBlank()) {
            throw ApiException.badRequest("Escribe un nombre");
        }
        return people.rename(id, body.name());
    }

    // ---------------------------------------------------------------- panel

    @GetMapping("/admin/api/people")
    public PeopleResponse list(@RequestParam(defaultValue = "false") boolean hidden) {
        return new PeopleResponse(people.status(), people.list(null, hidden));
    }

    @GetMapping("/admin/api/people/status")
    public PeopleService.Status status() {
        return people.status();
    }

    @PutMapping("/admin/api/people/enabled")
    public PeopleService.Status enable(@RequestBody EnabledBody body) {
        people.setEnabled(body.enabled());
        return people.status();
    }

    @DeleteMapping("/admin/api/people")
    @Operation(summary = "Borra todos los datos de rostros y los nombres")
    public PeopleService.Status wipe() {
        people.wipe();
        return people.status();
    }

    @GetMapping("/admin/api/people/{id}")
    public PeopleService.Details details(@PathVariable long id) {
        return people.details(id);
    }

    @PutMapping("/admin/api/people/{id}")
    public PeopleService.Person change(@PathVariable long id, @RequestBody PersonChange body) {
        if (body.hidden() != null) {
            return people.setHidden(id, body.hidden());
        }
        return people.rename(id, body.name());
    }

    @PostMapping("/admin/api/people/merge")
    public PeopleService.Person merge(@RequestBody MergeBody body) {
        if (body.ids() == null || body.ids().isEmpty() || body.into() == null) {
            throw ApiException.badRequest("Elige qué grupos unir");
        }
        return people.merge(body.ids(), body.into());
    }

    @PostMapping("/admin/api/people/{id}/distinct")
    public Map<String, Object> distinct(@PathVariable long id, @RequestBody IdBody other) {
        people.distinct(id, required(other));
        return Map.of("ok", true);
    }

    @PutMapping("/admin/api/people/{id}/cover")
    public Map<String, Object> cover(@PathVariable long id, @RequestBody IdBody face) {
        people.setCover(id, required(face));
        return Map.of("ok", true);
    }

    @PostMapping("/admin/api/people/{id}/remove")
    @Operation(summary = "«No es esta persona» en las fotos indicadas")
    public Map<String, Object> remove(@PathVariable long id, @RequestBody AssetsBody body) {
        if (body.assetIds() == null || body.assetIds().isEmpty()) {
            throw ApiException.badRequest("No hay nada seleccionado");
        }
        return Map.of("removed", people.removeFrom(id, body.assetIds()));
    }

    @GetMapping("/admin/api/people/{id}/face")
    public ResponseEntity<Resource> face(@PathVariable long id) throws IOException {
        return jpeg(people.cover(id, null), false);
    }

    @GetMapping("/admin/api/faces/{faceId}")
    public ResponseEntity<Resource> crop(@PathVariable long faceId) throws IOException {
        return jpeg(people.crop(faceId), true);
    }

    @PutMapping("/admin/api/faces/{faceId}")
    @Operation(summary = "Dice quién es un rostro concreto (sin nombre: quita el que tenía)")
    public Map<String, Object> setFace(@PathVariable long faceId, @RequestBody NameBody body) {
        people.setFace(faceId, body.name());
        return Map.of("ok", true);
    }

    @GetMapping("/admin/api/library/{assetId}/faces")
    public List<PeopleService.FaceInPhoto> facesIn(@PathVariable long assetId) {
        return people.facesIn(assetId);
    }

    private static long required(IdBody b) {
        if (b.id() == null) {
            throw ApiException.badRequest("Falta el id");
        }
        return b.id();
    }

    /** La cara de una persona puede cambiar (portada): se revalida. El recorte de un rostro concreto, no. */
    private static ResponseEntity<Resource> jpeg(Path p, boolean fixed) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG)
                .cacheControl(fixed ? CacheControl.maxAge(30, TimeUnit.DAYS).cachePrivate() : CacheControl.noCache().cachePrivate())
                .lastModified(p.toFile().lastModified()).body(new FileSystemResource(p));
    }
}
