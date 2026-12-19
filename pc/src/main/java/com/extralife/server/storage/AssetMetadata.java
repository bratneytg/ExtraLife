package com.extralife.server.storage;

import jakarta.validation.constraints.NotBlank;

/** Datos de MediaStore que envía el móvil y que se conservan en el manifiesto. */
public record AssetMetadata(
        @NotBlank String originalName,
        String relativePath,
        String volume,
        String mimeType,
        String mediaType,
        Long dateTaken,
        Long dateModified,
        Long dateAdded,
        Integer width,
        Integer height,
        Integer orientation,
        Boolean favorite,
        Long mediaStoreId,
        String bucketName
) {
    public String relativePathOrDefault() {
        if (relativePath == null || relativePath.isBlank()) {
            return "Otros/";
        }
        return relativePath.endsWith("/") ? relativePath : relativePath + "/";
    }
}
