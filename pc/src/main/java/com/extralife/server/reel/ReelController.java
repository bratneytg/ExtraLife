package com.extralife.server.reel;

import com.extralife.server.common.ApiException;
import com.extralife.server.settings.SettingsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Panel: crear reels del año, ver los creados y ajustar la IA opcional. */
@RestController
@RequestMapping("/admin/api/reels")
@Tag(name = "Reels", description = "Vídeos verticales con lo mejor del año, montados en este PC")
public class ReelController {

    public record SettingsBody(String aiKey, String aiModel, String music, Boolean clearKey) {
    }

    private final ReelService reels;
    private final SettingsService settings;
    private final JdbcTemplate jdbc;

    public ReelController(ReelService reels, SettingsService settings, JdbcTemplate jdbc) {
        this.reels = reels;
        this.settings = settings;
        this.jdbc = jdbc;
    }

    @GetMapping
    @Operation(summary = "Estado, reels creados, años disponibles y ajustes (la clave nunca se devuelve)")
    public Map<String, Object> overview() throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", reels.status());
        m.put("files", reels.list());
        m.put("folder", reels.folder().toString());
        m.put("hasAiKey", reels.hasAiKey());
        String model = settings.get(ReelService.AI_MODEL);
        m.put("aiModel", model == null || model.isBlank() ? ReelService.DEFAULT_MODEL : model);
        m.put("music", settings.get(ReelService.MUSIC));
        m.put("years", jdbc.queryForList("""
                SELECT y FROM (SELECT CAST(strftime('%Y', date_taken / 1000, 'unixepoch', 'localtime') AS INTEGER) y, COUNT(*) n
                FROM asset WHERE date_taken IS NOT NULL GROUP BY y) WHERE n >= 10 ORDER BY y DESC""", Integer.class));
        return m;
    }

    @PostMapping
    @Operation(summary = "Empieza a crear un reel")
    public ReelService.Status create(@RequestBody ReelService.Request r) {
        try {
            reels.start(r);
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_REEL", e.getMessage());
        } catch (IllegalStateException e) {
            throw new ApiException(HttpStatus.CONFLICT, "REEL_RUNNING", e.getMessage());
        }
        return reels.status();
    }

    @PutMapping("/settings")
    @Operation(summary = "Guarda la clave de la IA (opcional), el modelo y la música")
    public Map<String, Object> save(@RequestBody SettingsBody b) {
        if (Boolean.TRUE.equals(b.clearKey())) {
            settings.put(ReelService.AI_KEY, "");
        } else if (b.aiKey() != null && !b.aiKey().isBlank()) {
            settings.put(ReelService.AI_KEY, b.aiKey().strip());
        }
        if (b.aiModel() != null) {
            settings.put(ReelService.AI_MODEL, b.aiModel().strip());
        }
        if (b.music() != null) {
            String m = b.music().strip().replace("\"", "");
            if (!m.isEmpty() && !Files.isRegularFile(Path.of(m))) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_MUSIC", "No existe el archivo de música: " + m);
            }
            settings.put(ReelService.MUSIC, m);
        }
        return Map.of("hasAiKey", reels.hasAiKey());
    }

    @GetMapping("/file/{name}")
    @Operation(summary = "Reproduce o descarga un reel")
    public ResponseEntity<Resource> file(@PathVariable String name) {
        Path p = path(name);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("video/mp4")).body(new FileSystemResource(p));
    }

    @PostMapping("/file/{name}/reveal")
    @Operation(summary = "Muestra el reel en el Explorador de Windows")
    public Map<String, Object> reveal(@PathVariable String name) throws Exception {
        Path p = path(name);
        new ProcessBuilder(List.of("explorer.exe", "/select," + p)).start();
        return Map.of("ok", true);
    }

    private Path path(String name) {
        try {
            Path p = reels.file(name);
            if (!Files.isRegularFile(p)) {
                throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "No existe ese reel");
            }
            return p;
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_NAME", e.getMessage());
        }
    }
}
