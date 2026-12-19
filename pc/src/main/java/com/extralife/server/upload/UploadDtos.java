package com.extralife.server.upload;

import com.extralife.server.storage.AssetMetadata;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.List;

public final class UploadDtos {

    private UploadDtos() {
    }

    /** sha256 es opcional: si el móvil aún no lo ha calculado, el elemento cuenta como pendiente de subir. */
    public record PreflightItem(String sha256, @Positive long size) {
    }

    public record PreflightRequest(@NotNull List<@Valid PreflightItem> items) {
    }

    public record PreflightResponse(
            int totalItems,
            long totalBytes,
            List<String> alreadyStored,
            long bytesToUpload,
            long marginBytes,
            long freeBytes,
            boolean allowed,
            String reason) {
    }

    public record InitRequest(@NotBlank String sha256, @Positive long size, @NotNull @Valid AssetMetadata metadata) {
    }

    /** status: UPLOADING (seguir enviando desde receivedBytes) o ALREADY_STORED (no hace falta subir). */
    public record UploadState(
            String status,
            String uploadId,
            long size,
            long receivedBytes,
            int chunkSize,
            Long assetId) {
    }

    public record CompleteResponse(String status, long assetId, String sha256, String storedPath, boolean duplicate) {
    }
}
