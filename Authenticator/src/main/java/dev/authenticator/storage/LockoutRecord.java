package dev.authenticator.storage;

public record LockoutRecord(
        String lockKey,
        int failureCount,
        long lockedUntil,
        long lastFailureAt
) {
}
