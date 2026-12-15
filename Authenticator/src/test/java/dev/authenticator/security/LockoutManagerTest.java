package dev.authenticator.security;

import dev.authenticator.storage.DatabaseManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.NavigableMap;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LockoutManagerTest {

    @TempDir
    Path tempDir;

    private DatabaseManager db;
    private LockoutManager lockoutManager;

    @BeforeEach
    void setUp() throws SQLException {
        db = new DatabaseManager(tempDir.resolve("lockout.db"));
        db.init();
        NavigableMap<Integer, Integer> tiers = new TreeMap<>();
        tiers.put(5, 300);
        tiers.put(10, 1800);
        tiers.put(15, 7200);
        lockoutManager = new LockoutManager(db, tiers, 24);
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    @Test
    void triggersProgressiveTiersAndClearsOnReset() throws SQLException {
        long now = 1_000_000L;
        for (int i = 1; i <= 4; i++) {
            var res = lockoutManager.recordFailure("10.0.0.1", "steve", now);
            assertFalse(res.locked());
        }
        assertTrue(lockoutManager.getLockedUntil("10.0.0.1", "steve", now).isEmpty());

        var fifth = lockoutManager.recordFailure("10.0.0.1", "steve", now);
        assertTrue(fifth.locked());
        assertEquals(now + 300_000L, fifth.lockedUntil());
        assertTrue(lockoutManager.getLockedUntil("10.0.0.1", "steve", now + 1000L).isPresent());

        lockoutManager.clearUserLockout("steve");
        // IP is still locked until expiry
        assertTrue(lockoutManager.getLockedUntil("10.0.0.1", "steve", now + 1000L).isPresent());
        // After expiry, unlocked
        assertTrue(lockoutManager.getLockedUntil("10.0.0.1", "steve", now + 301_000L).isEmpty());
    }

    @Test
    void decaysStaleFailures() throws SQLException {
        long t0 = 1_000_000L;
        for (int i = 0; i < 4; i++) {
            lockoutManager.recordFailure("10.0.0.2", "alex", t0);
        }
        long afterDecay = t0 + (25L * 3600_000L);
        var res = lockoutManager.recordFailure("10.0.0.2", "alex", afterDecay);
        assertFalse(res.locked());
        assertEquals(1, res.failureCount());
    }
}
