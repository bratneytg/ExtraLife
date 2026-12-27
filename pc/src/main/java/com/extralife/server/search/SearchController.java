package com.extralife.server.search;

import com.extralife.server.common.ApiException;
import com.extralife.server.device.Device;
import com.extralife.server.device.DeviceAuthFilter;
import com.extralife.server.people.PeopleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashSet;
import java.util.List;

/** Búsqueda por contenido: el móvil envía solo el texto y recibe ids de archivo con su puntuación. */
@RestController
@Tag(name = "Búsqueda", description = "Buscar fotos por lo que aparece en ellas (analizado en este PC)")
public class SearchController {

    public record SearchResponse(String query, List<SearchService.Hit> hits, SearchService.Status status, List<String> people) {
    }

    private final SearchService search;
    private final PeopleService people;

    public SearchController(SearchService search, PeopleService people) {
        this.search = search;
        this.people = people;
    }

    @GetMapping("/api/v1/search")
    @Operation(summary = "Busca fotos de este dispositivo por su contenido (p. ej. «luna»)")
    public SearchResponse device(@RequestAttribute(DeviceAuthFilter.ATTR) Device device,
                                 @RequestParam String q, @RequestParam(defaultValue = "300") int limit) {
        return run(device.id(), q, limit);
    }

    @GetMapping("/admin/api/search")
    @Operation(summary = "Busca en todo el archivo por contenido (panel)")
    public SearchResponse admin(@RequestParam String q, @RequestParam(defaultValue = "300") int limit) {
        return run(null, q, limit);
    }

    @GetMapping("/admin/api/search/status")
    @Operation(summary = "Estado del análisis de fotos para la búsqueda")
    public SearchService.Status status() {
        return search.status();
    }

    private SearchResponse run(String deviceId, String q, int limit) {
        String query = q == null ? "" : q.strip();
        if (query.isEmpty() || query.length() > 200) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_QUERY", "Escribe qué quieres buscar");
        }
        try {
            // «Bratney» → sus fotos; «Bratney en la playa» → de sus fotos, las que encajan con «en la playa»
            PeopleService.ParsedQuery parsed = people.parse(query, deviceId);
            List<String> names = parsed.people().stream().map(PeopleService.Person::name).toList();
            if (names.isEmpty()) {
                return new SearchResponse(query, search.search(deviceId, query, limit), search.status(), names);
            }
            List<Long> ids = people.photosWith(parsed.people().stream().map(PeopleService.Person::id).toList(), deviceId);
            List<SearchService.Hit> hits = parsed.rest().isEmpty() || !search.textReady()
                    ? ids.stream().limit(5000).map(id -> new SearchService.Hit(id, 1f)).toList()
                    : search.search(deviceId, parsed.rest(), limit, new HashSet<>(ids));
            return new SearchResponse(query, hits, search.status(), names);
        } catch (IllegalStateException e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SEARCH_UNAVAILABLE", e.getMessage());
        } catch (Exception e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "SEARCH_FAILED", e.getMessage());
        }
    }
}
