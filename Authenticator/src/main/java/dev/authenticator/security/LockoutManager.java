package dev.authenticator.security;

import dev.authenticator.storage.DatabaseManager;
import dev.authenticator.storage.LockoutRecord;

import java.sql.SQLException;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.OptionalLong;

public final class LockoutManager {

    private final DatabaseManager database;
    private final NavigableMap<Integer, Integer> lockoutTiers;
    private final long decayMillis;

    public LockoutManager(DatabaseManager database, NavigableMap<Integer, Integer> lockoutTiers, int decayHours) {
        this.database = database;
        this.lockoutTiers = lockoutTiers;
        this.decayMillis = decayHours * 3600_000L;
    }

    public OptionalLong getLockedUntil(String ip, String usernameLower, long now) throws SQLException {
        long maxLockedUntil = 0L;

        Optional<LockoutRecord> ipRec = database.getLockout("ip:" + ip);
        if (ipRec.isPresent() && ipRec.get().lockedUntil() > now) {
            maxLockedUntil = Math.max(maxLockedUntil, ipRec.get().lockedUntil());
        }

        Optional<LockoutRecord> userRec = database.getLockout("user:" + usernameLower);
        if (userRec.isPresent() && userRec.get().lockedUntil() > now) {
            maxLockedUntil = Math.max(maxLockedUntil, userRec.get().lockedUntil());
        }

        return maxLockedUntil > now ? OptionalLong.of(maxLockedUntil) : OptionalLong.empty();
    }

    public LockoutResult recordFailure(String ip, String usernameLower, long now) throws SQLException {
        LockoutResult ipRes = recordKeyFailure("ip:" + ip, now);
        LockoutResult userRes = recordKeyFailure("user:" + usernameLower, now);

        boolean locked = ipRes.locked() || userRes.locked();
        long until = Math.max(ipRes.lockedUntil(), userRes.lockedUntil());
        return new LockoutResult(locked, until, Math.max(ipRes.failureCount(), userRes.failureCount()));
    }

    private LockoutResult recordKeyFailure(String lockKey, long now) throws SQLException {
        Optional<LockoutRecord> existingOpt = database.getLockout(lockKey);
        int failures = 0;
        long currentLockedUntil = 0L;

        if (existingOpt.isPresent()) {
            LockoutRecord existing = existingOpt.get();
            if (now - existing.lastFailureAt() <= decayMillis) {
                failures = existing.failureCount();
                currentLockedUntil = existing.lockedUntil();
            }
        }

        failures++;
        long newLockedUntil = currentLockedUntil > now ? currentLockedUntil : 0L;

        Map.Entry<Integer, Integer> tier = lockoutTiers.floorEntry(failures);
        if (tier != null) {
            long tierUntil = now + (tier.getValue() * 1000L);
            if (tierUntil > newLockedUntil) {
                newLockedUntil = tierUntil;
            }
        }

        database.upsertLockout(new LockoutRecord(lockKey, failures, newLockedUntil, now));
        return new LockoutResult(newLockedUntil > now, newLockedUntil, failures);
    }

    public void clearUserLockout(String usernameLower) throws SQLException {
        database.deleteLockout("user:" + usernameLower);
    }

    public void clearIpLockoutIfUnlocked(String ip, long now) throws SQLException {
        Optional<LockoutRecord> existing = database.getLockout("ip:" + ip);
        if (existing.isPresent() && existing.get().lockedUntil() <= now) {
            database.deleteLockout("ip:" + ip);
        }
    }

    public static String formatRemainingTime(long millis) {
        long totalSeconds = Math.max(1L, (millis + 999L) / 1000L);
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0) {
            return hours + "h " + minutes + "m";
        }
        if (minutes > 0) {
            return minutes + "m " + seconds + "s";
        }
        return seconds + "s";
    }

    public record LockoutResult(boolean locked, long lockedUntil, int failureCount) {
    }
}
