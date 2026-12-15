package dev.authenticator.storage;

import java.util.UUID;

public record AccountRecord(
        UUID uuid,
        String username,
        String usernameLower,
        String passwordHash,
        String registeredIp,
        String lastIp,
        long createdAt,
        Long lastLoginAt,
        long updatedAt
) {
}
