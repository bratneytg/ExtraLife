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
        String archivedAt,
        java.util.List<PersonTag> people
) {
    public static final String FORMAT = "extralife.asset/1";

    public static Manifest of(String deviceId, String storedName, String sha256, long size,
                              AssetMetadata m, String archivedAt) {
        return new Manifest(FORMAT, deviceId, m.originalName(), m.relativePathOrDefault(), storedName, sha256, size,
                m.mimeType(), m.mediaType() == null ? "image" : m.mediaType(), m.dateTaken(), m.dateModified(),
                m.dateAdded(), m.width(), m.height(), m.orientation(), m.favorite(), m.mediaStoreId(),
                m.bucketName(), m.volume(), archivedAt, null);
    }

    /**
     * Persona reconocida en la foto. La posición es relativa (0..1) sobre la foto ya girada;
     * {@code confirmed} indica que lo dijo el usuario y no solo el reconocimiento automático.
     */
    public record PersonTag(String name, double x, double y, double w, double h, boolean confirmed) {
    }

    public Manifest withFavorite(boolean value) {
        return new Manifest(format, deviceId, originalName, originalRelativePath, storedName, sha256, size, mimeType,
                mediaType, dateTaken, dateModified, dateAdded, width, height, orientation, value, mediaStoreId,
                bucketName, volume, archivedAt, people);
    }

    /** {@code null} o vacío quita las etiquetas. */
    public Manifest withPeople(java.util.List<PersonTag> tags) {
        return new Manifest(format, deviceId, originalName, originalRelativePath, storedName, sha256, size, mimeType,
                mediaType, dateTaken, dateModified, dateAdded, width, height, orientation, favorite, mediaStoreId,
                bucketName, volume, archivedAt, tags == null || tags.isEmpty() ? null : tags);
    }
}
