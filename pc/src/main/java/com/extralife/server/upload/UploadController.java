package com.extralife.server.upload;

import com.extralife.server.device.Device;
import com.extralife.server.device.DeviceAuthFilter;
import com.extralife.server.upload.UploadDtos.CompleteResponse;
import com.extralife.server.upload.UploadDtos.InitRequest;
import com.extralife.server.upload.UploadDtos.PreflightRequest;
import com.extralife.server.upload.UploadDtos.PreflightResponse;
import com.extralife.server.upload.UploadDtos.UploadState;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

@RestController
@RequestMapping("/api/v1/uploads")
@Tag(name = "Subidas", description = "Subidas por trozos, reanudables y verificadas con SHA-256")
public class UploadController {

    private final UploadService uploads;

    public UploadController(UploadService uploads) {
        this.uploads = uploads;
    }

    @PostMapping("/preflight")
    @Operation(summary = "Comprueba espacio y duplicados antes de archivar una selección")
    public PreflightResponse preflight(@RequestAttribute(DeviceAuthFilter.ATTR) Device device,
                                       @Valid @RequestBody PreflightRequest req) {
        return uploads.preflight(device, req.items());
    }

    @PostMapping
    @Operation(summary = "Inicia o reanuda la subida de un archivo (idempotente por sha256)")
    public UploadState init(@RequestAttribute(DeviceAuthFilter.ATTR) Device device,
                            @Valid @RequestBody InitRequest req) throws IOException {
        return uploads.init(device, req);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Estado de una subida (bytes recibidos)")
    public UploadState state(@RequestAttribute(DeviceAuthFilter.ATTR) Device device, @PathVariable String id) {
        return uploads.state(device, id);
    }

    @PutMapping(value = "/{id}/chunks", consumes = "application/octet-stream")
    @Operation(summary = "Envía un trozo en el offset indicado")
    public UploadState chunk(@RequestAttribute(DeviceAuthFilter.ATTR) Device device, @PathVariable String id,
                             @RequestParam long offset,
                             @RequestHeader(value = "X-Chunk-SHA256", required = false) String chunkSha,
                             HttpServletRequest request) throws IOException {
        return uploads.appendChunk(device, id, offset, request.getContentLengthLong(), chunkSha, request.getInputStream());
    }

    @PostMapping("/{id}/complete")
    @Operation(summary = "Verifica el SHA-256 completo y archiva el archivo")
    public CompleteResponse complete(@RequestAttribute(DeviceAuthFilter.ATTR) Device device,
                                     @PathVariable String id) throws IOException {
        return uploads.complete(device, id);
    }
}
