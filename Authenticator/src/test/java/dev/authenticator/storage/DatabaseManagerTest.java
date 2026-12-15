package dev.authenticator.storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseManagerTest {

    @TempDir
    Path tempDir;

    private DatabaseManager db;

    @BeforeEach
    void setUp() throws SQLException {
        db = new DatabaseManager(tempDir.resolve("test.db"));
        db.init();
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    @Test
    void accountCrudAndCaseSpoofingUniqueConstraint() throws SQLException {
        UUID uuid1 = UUID.randomUUID();
        long now = System.currentTimeMillis();
        db.createAccount(new AccountRecord(uuid1, "Steve", "steve", "$argon2id$hash1", "127.0.0.1", "127.0.0.1", now, now, now));

        Optional<AccountRecord> byUuid = db.findAccountByUuid(uuid1);
        assertTrue(byUuid.isPresent());
        assertEquals("Steve", byUuid.get().username());
        assertEquals(1, db.countAccountsByIp("127.0.0.1"));

        // Different UUID but same username_lower must fail UNIQUE constraint
        UUID uuid2 = UUID.randomUUID();
        assertThrows(SQLException.class, () ->
                db.createAccount(new AccountRecord(uuid2, "steve", "steve", "$argon2id$hash2", "127.0.0.1", "127.0.0.1", now, now, now)));

        assertTrue(db.updatePassword(uuid1, "$argon2id$newHash", now + 10));
        assertEquals("$argon2id$newHash", db.findAccountByUuid(uuid1).orElseThrow().passwordHash());

        assertTrue(db.deleteAccount(uuid1));
        assertFalse(db.deleteAccount(uuid1));
        assertTrue(db.findAccountByUuid(uuid1).isEmpty());
    }

    @Test
    void snapshotSaveLoadAndMarkActiveClearsVehicle() throws SQLException {
        UUID uuid = UUID.randomUUID();
        byte[] inv = new byte[]{1, 2, 3};
        byte[] pots = new byte[]{4, 5};
        byte[] veh = new byte[]{9, 8, 7};

        PlayerSnapshot snap = new PlayerSnapshot(
                uuid, true, "world", 10.5, 64.0, -20.5, 90.0f, 15.0f, "SURVIVAL",
                inv, 4, 18.5, 2.0, 17, 4.5f, 0.2f, 12, 0.4f, 250, pots,
                0.1, -0.3, 0.2, 4.5f, true, false, true, false, false,
                20, 0, 280, 300,
                VehicleMode.SERIALIZED, veh, UUID.randomUUID().toString(), "world", 10.5, 64.0, -20.5,
                System.currentTimeMillis()
        );
        db.saveSnapshot(snap);

        PlayerSnapshot loaded = db.findSnapshot(uuid).orElseThrow();
        assertTrue(loaded.cleanQuit());
        assertEquals(VehicleMode.SERIALIZED, loaded.vehicleMode());
        assertArrayEquals(inv, loaded.inventoryBytes());
        assertArrayEquals(veh, loaded.vehicleBytes());
        assertTrue(loaded.gliding());

        db.markSnapshotActiveAndClearVehicle(uuid);
        PlayerSnapshot afterActive = db.findSnapshot(uuid).orElseThrow();
        assertFalse(afterActive.cleanQuit());
        assertEquals(VehicleMode.NONE, afterActive.vehicleMode());
        assertNull(afterActive.vehicleBytes());
        assertNull(afterActive.vehicleUuid());
    }

    @Test
    void auditLogAppendsWithoutThrowing() throws SQLException {
        db.appendAuditLog("LOGIN_SUCCESS", "Steve", UUID.randomUUID(), "127.0.0.1", "ok");
    }
}
