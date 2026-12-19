package com.extralife.server.device;

public record Device(
        String id,
        String name,
        String model,
        String folderName,
        String createdAt,
        String lastSeenAt,
        boolean revoked,
        boolean hasToken
) {
}
