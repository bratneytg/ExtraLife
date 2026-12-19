package com.extralife.server.storage;

/**
 * Manifiesto autodescriptivo que acompaña a cada archivo
 * ({@code <carpeta>/.extralife/<archivo>.json}). Basta para reconstruir el índice.
 */
public record Manifest(
        String format,
        String deviceId,
        String originalName,
        String originalRelativePath,
        String storedName,
        String sha256,
        long size,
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
        String bucketName,
        String volume,
        String archivedAt
) {
    public static final String FORMAT = "extralife.asset/1";

    public static Manifest of(String deviceId, String storedName, String sha256, long size,
                              AssetMetadata m, String archivedAt) {
        return new Manifest(FORMAT, deviceId, m.originalName(), m.relativePathOrDefault(), storedName, sha256, size,
                m.mimeType(), m.mediaType() == null ? "image" : m.mediaType(), m.dateTaken(), m.dateModified(),
                m.dateAdded(), m.width(), m.height(), m.orientation(), m.favorite(), m.mediaStoreId(),
                m.bucketName(), m.volume(), archivedAt);
    }
}
