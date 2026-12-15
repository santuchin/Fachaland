package dev.authenticator.storage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

public final class DatabaseManager {

    private final Path databasePath;
    private final ReentrantLock lock = new ReentrantLock(true);
    private Connection connection;

    public DatabaseManager(Path databasePath) {
        this.databasePath = databasePath;
    }

    public void init() throws SQLException {
        lock.lock();
        try {
            if (databasePath.getParent() != null) {
                Files.createDirectories(databasePath.getParent());
            }
            connection = DriverManager.getConnection("jdbc:sqlite:" + databasePath.toAbsolutePath());
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL;");
                st.execute("PRAGMA synchronous=FULL;");
                st.execute("PRAGMA foreign_keys=ON;");
                st.execute("PRAGMA busy_timeout=5000;");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS accounts (
                            uuid TEXT PRIMARY KEY,
                            username TEXT NOT NULL,
                            username_lower TEXT NOT NULL UNIQUE,
                            password_hash TEXT NOT NULL,
                            registered_ip TEXT NOT NULL,
                            last_ip TEXT NOT NULL,
                            created_at INTEGER NOT NULL,
                            last_login_at INTEGER,
                            updated_at INTEGER NOT NULL
                        );
                        """);

                st.execute("""
                        CREATE TABLE IF NOT EXISTS player_snapshots (
                            uuid TEXT PRIMARY KEY,
                            clean_quit INTEGER NOT NULL,
                            world_name TEXT NOT NULL,
                            x REAL NOT NULL,
                            y REAL NOT NULL,
                            z REAL NOT NULL,
                            yaw REAL NOT NULL,
                            pitch REAL NOT NULL,
                            gamemode TEXT NOT NULL,
                            inventory_bytes BLOB NOT NULL,
                            held_slot INTEGER NOT NULL,
                            health REAL NOT NULL,
                            absorption REAL NOT NULL,
                            food_level INTEGER NOT NULL,
                            saturation REAL NOT NULL,
                            exhaustion REAL NOT NULL,
                            exp_level INTEGER NOT NULL,
                            exp_progress REAL NOT NULL,
                            total_exp INTEGER NOT NULL,
                            potion_effects_bytes BLOB NOT NULL,
                            vel_x REAL NOT NULL,
                            vel_y REAL NOT NULL,
                            vel_z REAL NOT NULL,
                            fall_distance REAL NOT NULL,
                            gliding INTEGER NOT NULL,
                            swimming INTEGER NOT NULL,
                            sprinting INTEGER NOT NULL,
                            flying INTEGER NOT NULL,
                            allow_flight INTEGER NOT NULL,
                            fire_ticks INTEGER NOT NULL,
                            freeze_ticks INTEGER NOT NULL,
                            remaining_air INTEGER NOT NULL,
                            max_air INTEGER NOT NULL,
                            vehicle_mode TEXT NOT NULL,
                            vehicle_bytes BLOB,
                            vehicle_uuid TEXT,
                            vehicle_world TEXT,
                            vehicle_x REAL,
                            vehicle_y REAL,
                            vehicle_z REAL,
                            saved_at INTEGER NOT NULL
                        );
                        """);

                st.execute("""
                        CREATE TABLE IF NOT EXISTS lockouts (
                            lock_key TEXT PRIMARY KEY,
                            failure_count INTEGER NOT NULL,
                            locked_until INTEGER NOT NULL,
                            last_failure_at INTEGER NOT NULL
                        );
                        """);

                st.execute("""
                        CREATE TABLE IF NOT EXISTS audit_log (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            event_type TEXT NOT NULL,
                            username TEXT,
                            uuid TEXT,
                            ip TEXT,
                            details TEXT,
                            created_at INTEGER NOT NULL
                        );
                        """);

                st.execute("CREATE INDEX IF NOT EXISTS idx_accounts_ip ON accounts(registered_ip);");
                st.execute("CREATE INDEX IF NOT EXISTS idx_audit_created ON audit_log(created_at);");
            }
        } catch (Exception e) {
            if (e instanceof SQLException sqlEx) {
                throw sqlEx;
            }
            throw new SQLException("Failed to initialize SQLite database", e);
        } finally {
            lock.unlock();
        }
    }

    public Optional<AccountRecord> findAccountByUuid(UUID uuid) throws SQLException {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT uuid, username, username_lower, password_hash, registered_ip, last_ip, created_at, last_login_at, updated_at FROM accounts WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapAccount(rs));
                }
                return Optional.empty();
            }
        } finally {
            lock.unlock();
        }
    }

    public Optional<AccountRecord> findAccountByUsernameLower(String usernameLower) throws SQLException {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT uuid, username, username_lower, password_hash, registered_ip, last_ip, created_at, last_login_at, updated_at FROM accounts WHERE username_lower = ?")) {
            ps.setString(1, usernameLower);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapAccount(rs));
                }
                return Optional.empty();
            }
        } finally {
            lock.unlock();
        }
    }

    public int countAccountsByIp(String ip) throws SQLException {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT COUNT(*) FROM accounts WHERE registered_ip = ?")) {
            ps.setString(1, ip);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } finally {
            lock.unlock();
        }
    }

    public void createAccount(AccountRecord account) throws SQLException {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO accounts (uuid, username, username_lower, password_hash, registered_ip, last_ip, created_at, last_login_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            ps.setString(1, account.uuid().toString());
            ps.setString(2, account.username());
            ps.setString(3, account.usernameLower());
            ps.setString(4, account.passwordHash());
            ps.setString(5, account.registeredIp());
            ps.setString(6, account.lastIp());
            ps.setLong(7, account.createdAt());
            if (account.lastLoginAt() != null) {
                ps.setLong(8, account.lastLoginAt());
            } else {
                ps.setNull(8, Types.INTEGER);
            }
            ps.setLong(9, account.updatedAt());
            ps.executeUpdate();
        } finally {
            lock.unlock();
        }
    }

    public boolean updatePassword(UUID uuid, String newHash, long now) throws SQLException {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE accounts SET password_hash = ?, updated_at = ? WHERE uuid = ?")) {
            ps.setString(1, newHash);
            ps.setLong(2, now);
            ps.setString(3, uuid.toString());
            return ps.executeUpdate() > 0;
        } finally {
            lock.unlock();
        }
    }

    public void updateLastLogin(UUID uuid, String ip, long now) throws SQLException {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement(
                "UPDATE accounts SET last_ip = ?, last_login_at = ?, updated_at = ? WHERE uuid = ?")) {
            ps.setString(1, ip);
            ps.setLong(2, now);
            ps.setLong(3, now);
            ps.setString(4, uuid.toString());
            ps.executeUpdate();
        } finally {
            lock.unlock();
        }
    }

    public boolean deleteAccount(UUID uuid) throws SQLException {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM accounts WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            return ps.executeUpdate() > 0;
        } finally {
            lock.unlock();
        }
    }

    public void saveSnapshot(PlayerSnapshot s) throws SQLException {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO player_snapshots (
                    uuid, clean_quit, world_name, x, y, z, yaw, pitch, gamemode,
                    inventory_bytes, held_slot, health, absorption, food_level, saturation, exhaustion,
                    exp_level, exp_progress, total_exp, potion_effects_bytes,
                    vel_x, vel_y, vel_z, fall_distance, gliding, swimming, sprinting, flying, allow_flight,
                    fire_ticks, freeze_ticks, remaining_air, max_air,
                    vehicle_mode, vehicle_bytes, vehicle_uuid, vehicle_world, vehicle_x, vehicle_y, vehicle_z, saved_at
                ) VALUES (
                    ?, ?, ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?, ?, ?
                )
                ON CONFLICT(uuid) DO UPDATE SET
                    clean_quit = excluded.clean_quit,
                    world_name = excluded.world_name,
                    x = excluded.x,
                    y = excluded.y,
                    z = excluded.z,
                    yaw = excluded.yaw,
                    pitch = excluded.pitch,
                    gamemode = excluded.gamemode,
                    inventory_bytes = excluded.inventory_bytes,
                    held_slot = excluded.held_slot,
                    health = excluded.health,
                    absorption = excluded.absorption,
                    food_level = excluded.food_level,
                    saturation = excluded.saturation,
                    exhaustion = excluded.exhaustion,
                    exp_level = excluded.exp_level,
                    exp_progress = excluded.exp_progress,
                    total_exp = excluded.total_exp,
                    potion_effects_bytes = excluded.potion_effects_bytes,
                    vel_x = excluded.vel_x,
                    vel_y = excluded.vel_y,
                    vel_z = excluded.vel_z,
                    fall_distance = excluded.fall_distance,
                    gliding = excluded.gliding,
                    swimming = excluded.swimming,
                    sprinting = excluded.sprinting,
                    flying = excluded.flying,
                    allow_flight = excluded.allow_flight,
                    fire_ticks = excluded.fire_ticks,
                    freeze_ticks = excluded.freeze_ticks,
                    remaining_air = excluded.remaining_air,
                    max_air = excluded.max_air,
                    vehicle_mode = excluded.vehicle_mode,
                    vehicle_bytes = excluded.vehicle_bytes,
                    vehicle_uuid = excluded.vehicle_uuid,
                    vehicle_world = excluded.vehicle_world,
                    vehicle_x = excluded.vehicle_x,
                    vehicle_y = excluded.vehicle_y,
                    vehicle_z = excluded.vehicle_z,
                    saved_at = excluded.saved_at
                """)) {
            ps.setString(1, s.uuid().toString());
            ps.setInt(2, s.cleanQuit() ? 1 : 0);
            ps.setString(3, s.worldName());
            ps.setDouble(4, s.x());
            ps.setDouble(5, s.y());
            ps.setDouble(6, s.z());
            ps.setFloat(7, s.yaw());
            ps.setFloat(8, s.pitch());
            ps.setString(9, s.gamemode());
            ps.setBytes(10, s.inventoryBytes());
            ps.setInt(11, s.heldSlot());
            ps.setDouble(12, s.health());
            ps.setDouble(13, s.absorption());
            ps.setInt(14, s.foodLevel());
            ps.setFloat(15, s.saturation());
            ps.setFloat(16, s.exhaustion());
            ps.setInt(17, s.expLevel());
            ps.setFloat(18, s.expProgress());
            ps.setInt(19, s.totalExp());
            ps.setBytes(20, s.potionEffectsBytes());
            ps.setDouble(21, s.velX());
            ps.setDouble(22, s.velY());
            ps.setDouble(23, s.velZ());
            ps.setFloat(24, s.fallDistance());
            ps.setInt(25, s.gliding() ? 1 : 0);
            ps.setInt(26, s.swimming() ? 1 : 0);
            ps.setInt(27, s.sprinting() ? 1 : 0);
            ps.setInt(28, s.flying() ? 1 : 0);
            ps.setInt(29, s.allowFlight() ? 1 : 0);
            ps.setInt(30, s.fireTicks());
            ps.setInt(31, s.freezeTicks());
            ps.setInt(32, s.remainingAir());
            ps.setInt(33, s.maxAir());
            ps.setString(34, s.vehicleMode().name());
            if (s.vehicleBytes() != null) {
                ps.setBytes(35, s.vehicleBytes());
            } else {
                ps.setNull(35, Types.BLOB);
            }
            ps.setString(36, s.vehicleUuid());
            ps.setString(37, s.vehicleWorld());
            if (s.vehicleX() != null) {
                ps.setDouble(38, s.vehicleX());
            } else {
                ps.setNull(38, Types.REAL);
            }
            if (s.vehicleY() != null) {
                ps.setDouble(39, s.vehicleY());
            } else {
                ps.setNull(39, Types.REAL);
            }
            if (s.vehicleZ() != null) {
                ps.setDouble(40, s.vehicleZ());
            } else {
                ps.setNull(40, Types.REAL);
            }
            ps.setLong(41, s.savedAt());
            ps.executeUpdate();
        } finally {
            lock.unlock();
        }
    }

    public Optional<PlayerSnapshot> findSnapshot(UUID uuid) throws SQLException {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT * FROM player_snapshots WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapSnapshot(rs));
                }
                return Optional.empty();
            }
        } finally {
            lock.unlock();
        }
    }

    public void markSnapshotActiveAndClearVehicle(UUID uuid) throws SQLException {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("""
                UPDATE player_snapshots
                SET clean_quit = 0,
                    vehicle_mode = 'NONE',
                    vehicle_bytes = NULL,
                    vehicle_uuid = NULL
                WHERE uuid = ?
                """)) {
            ps.setString(1, uuid.toString());
            ps.executeUpdate();
        } finally {
            lock.unlock();
        }
    }

    public Optional<LockoutRecord> getLockout(String lockKey) throws SQLException {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT lock_key, failure_count, locked_until, last_failure_at FROM lockouts WHERE lock_key = ?")) {
            ps.setString(1, lockKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(new LockoutRecord(
                            rs.getString("lock_key"),
                            rs.getInt("failure_count"),
                            rs.getLong("locked_until"),
                            rs.getLong("last_failure_at")
                    ));
                }
                return Optional.empty();
            }
        } finally {
            lock.unlock();
        }
    }

    public void upsertLockout(LockoutRecord record) throws SQLException {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO lockouts (lock_key, failure_count, locked_until, last_failure_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT(lock_key) DO UPDATE SET
                    failure_count = excluded.failure_count,
                    locked_until = excluded.locked_until,
                    last_failure_at = excluded.last_failure_at
                """)) {
            ps.setString(1, record.lockKey());
            ps.setInt(2, record.failureCount());
            ps.setLong(3, record.lockedUntil());
            ps.setLong(4, record.lastFailureAt());
            ps.executeUpdate();
        } finally {
            lock.unlock();
        }
    }

    public void deleteLockout(String lockKey) throws SQLException {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement(
                "DELETE FROM lockouts WHERE lock_key = ?")) {
            ps.setString(1, lockKey);
            ps.executeUpdate();
        } finally {
            lock.unlock();
        }
    }

    public void appendAuditLog(String eventType, String username, UUID uuid, String ip, String details) throws SQLException {
        lock.lock();
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO audit_log (event_type, username, uuid, ip, details, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """)) {
            ps.setString(1, eventType);
            ps.setString(2, username);
            ps.setString(3, uuid != null ? uuid.toString() : null);
            ps.setString(4, ip);
            ps.setString(5, details);
            ps.setLong(6, System.currentTimeMillis());
            ps.executeUpdate();
        } finally {
            lock.unlock();
        }
    }

    public void close() {
        lock.lock();
        try {
            if (connection != null && !connection.isClosed()) {
                try (Statement st = connection.createStatement()) {
                    st.execute("PRAGMA wal_checkpoint(TRUNCATE);");
                } catch (SQLException ignored) {
                }
                connection.close();
            }
        } catch (SQLException ignored) {
        } finally {
            lock.unlock();
        }
    }

    private static AccountRecord mapAccount(ResultSet rs) throws SQLException {
        long lastLoginRaw = rs.getLong("last_login_at");
        Long lastLogin = rs.wasNull() ? null : lastLoginRaw;
        return new AccountRecord(
                UUID.fromString(rs.getString("uuid")),
                rs.getString("username"),
                rs.getString("username_lower"),
                rs.getString("password_hash"),
                rs.getString("registered_ip"),
                rs.getString("last_ip"),
                rs.getLong("created_at"),
                lastLogin,
                rs.getLong("updated_at")
        );
    }

    private static PlayerSnapshot mapSnapshot(ResultSet rs) throws SQLException {
        double vxRaw = rs.getDouble("vehicle_x");
        Double vx = rs.wasNull() ? null : vxRaw;
        double vyRaw = rs.getDouble("vehicle_y");
        Double vy = rs.wasNull() ? null : vyRaw;
        double vzRaw = rs.getDouble("vehicle_z");
        Double vz = rs.wasNull() ? null : vzRaw;

        VehicleMode vehicleMode;
        try {
            vehicleMode = VehicleMode.valueOf(rs.getString("vehicle_mode"));
        } catch (IllegalArgumentException ex) {
            vehicleMode = VehicleMode.NONE;
        }

        return new PlayerSnapshot(
                UUID.fromString(rs.getString("uuid")),
                rs.getInt("clean_quit") == 1,
                rs.getString("world_name"),
                rs.getDouble("x"),
                rs.getDouble("y"),
                rs.getDouble("z"),
                rs.getFloat("yaw"),
                rs.getFloat("pitch"),
                rs.getString("gamemode"),
                rs.getBytes("inventory_bytes"),
                rs.getInt("held_slot"),
                rs.getDouble("health"),
                rs.getDouble("absorption"),
                rs.getInt("food_level"),
                rs.getFloat("saturation"),
                rs.getFloat("exhaustion"),
                rs.getInt("exp_level"),
                rs.getFloat("exp_progress"),
                rs.getInt("total_exp"),
                rs.getBytes("potion_effects_bytes"),
                rs.getDouble("vel_x"),
                rs.getDouble("vel_y"),
                rs.getDouble("vel_z"),
                rs.getFloat("fall_distance"),
                rs.getInt("gliding") == 1,
                rs.getInt("swimming") == 1,
                rs.getInt("sprinting") == 1,
                rs.getInt("flying") == 1,
                rs.getInt("allow_flight") == 1,
                rs.getInt("fire_ticks"),
                rs.getInt("freeze_ticks"),
                rs.getInt("remaining_air"),
                rs.getInt("max_air"),
                vehicleMode,
                rs.getBytes("vehicle_bytes"),
                rs.getString("vehicle_uuid"),
                rs.getString("vehicle_world"),
                vx,
                vy,
                vz,
                rs.getLong("saved_at")
        );
    }
}
