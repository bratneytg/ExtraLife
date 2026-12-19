package com.extralife.server.asset;

public record Asset(
        long id,
        String deviceId,
        String sha256,
        long size,
        String mimeType,
        String mediaType,
        String originalRelativePath,
        String originalName,
        String storedRelPath,
        Long dateTaken,
        Long dateModified,
        Long dateAdded,
        Integer width,
        Integer height,
        Integer orientation,
        boolean favorite,
        Long mediaStoreId,
        String archivedAt,
        String lastVerifiedAt,
        String verifyStatus
) {
}
