package dev.authenticator.security;

import com.destroystokyo.paper.profile.ProfileProperty;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.scheduler.BukkitTask;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public final class SessionManager {

    public enum AuthPhase {
        REGISTER_ENTER,
        REGISTER_CONFIRM,
        LOGIN,
        AUTHENTICATED
    }

    public static final class PendingLoginContext {
        private final UUID uuid;
        private final String username;
        private final String usernameLower;
        private final String ip;
        private final boolean registered;
        private final boolean hasCleanQuitSnapshot;
        private volatile Location fallbackVanillaSpawn;
        private volatile boolean newPlayer;
        private volatile ProfileProperty savedTextures;

        public PendingLoginContext(
                UUID uuid,
                String username,
                String ip,
                boolean registered,
                boolean hasCleanQuitSnapshot
        ) {
            this.uuid = uuid;
            this.username = username;
            this.usernameLower = username.toLowerCase(Locale.ROOT);
            this.ip = ip;
            this.registered = registered;
            this.hasCleanQuitSnapshot = hasCleanQuitSnapshot;
        }

        public UUID uuid() {
            return uuid;
        }

        public String username() {
            return username;
        }

        public String usernameLower() {
            return usernameLower;
        }

        public String ip() {
            return ip;
        }

        public boolean registered() {
            return registered;
        }

        public boolean hasCleanQuitSnapshot() {
            return hasCleanQuitSnapshot;
        }

        public Location fallbackVanillaSpawn() {
            return fallbackVanillaSpawn;
        }

        public void setFallbackVanillaSpawn(Location fallbackVanillaSpawn) {
            this.fallbackVanillaSpawn = fallbackVanillaSpawn;
        }

        public boolean isNewPlayer() {
            return newPlayer;
        }

        public void setNewPlayer(boolean newPlayer) {
            this.newPlayer = newPlayer;
        }

        public ProfileProperty savedTextures() {
            return savedTextures;
        }

        public void setSavedTextures(ProfileProperty savedTextures) {
            this.savedTextures = savedTextures;
        }
    }

    public static final class AuthSession {
        private final UUID uuid;
        private final String username;
        private final String usernameLower;
        private final String ip;
        private final long createdAtMillis;
        private final int timeoutSeconds;
        private final AtomicBoolean verifying = new AtomicBoolean(false);

        private volatile AuthPhase phase;
        private volatile int failedAttempts;
        private volatile String pendingPasswordCandidate;
        private volatile BukkitTask timeoutTask;
        private volatile BukkitTask promptTask;
        private volatile Component pendingJoinMessage;
        private volatile Component feedbackMessage;
        private volatile long feedbackUntilMillis;
        private volatile boolean feedbackDisplayed;
        private volatile BossBar timerBossBar;
        private volatile ProfileProperty savedTextures;

        public AuthSession(UUID uuid, String username, String ip, AuthPhase initialPhase, int timeoutSeconds) {
            this.uuid = uuid;
            this.username = username;
            this.usernameLower = username.toLowerCase(Locale.ROOT);
            this.ip = ip;
            this.createdAtMillis = System.currentTimeMillis();
            this.phase = initialPhase;
            this.timeoutSeconds = timeoutSeconds;
        }

        public UUID uuid() {
            return uuid;
        }

        public String username() {
            return username;
        }

        public String usernameLower() {
            return usernameLower;
        }

        public String ip() {
            return ip;
        }

        public long createdAtMillis() {
            return createdAtMillis;
        }

        public int timeoutSeconds() {
            return timeoutSeconds;
        }

        public int remainingTimeoutSeconds() {
            long elapsed = (System.currentTimeMillis() - createdAtMillis) / 1000L;
            return (int) Math.max(0L, timeoutSeconds - elapsed);
        }

        public AuthPhase phase() {
            return phase;
        }

        public void setPhase(AuthPhase phase) {
            this.phase = phase;
        }

        public int incrementFailedAttempts() {
            return ++failedAttempts;
        }

        public int failedAttempts() {
            return failedAttempts;
        }

        public boolean tryBeginVerification() {
            return verifying.compareAndSet(false, true);
        }

        public void endVerification() {
            verifying.set(false);
        }

        public String pendingPasswordCandidate() {
            return pendingPasswordCandidate;
        }

        public void setPendingPasswordCandidate(String pendingPasswordCandidate) {
            this.pendingPasswordCandidate = pendingPasswordCandidate;
        }

        public void clearPendingPasswordCandidate() {
            this.pendingPasswordCandidate = null;
        }

        public void setTimeoutTask(BukkitTask timeoutTask) {
            this.timeoutTask = timeoutTask;
        }

        public void setPromptTask(BukkitTask promptTask) {
            this.promptTask = promptTask;
        }

        public Component pendingJoinMessage() {
            return pendingJoinMessage;
        }

        public void setPendingJoinMessage(Component pendingJoinMessage) {
            this.pendingJoinMessage = pendingJoinMessage;
        }

        public void setFeedback(Component message, long durationMillis) {
            this.feedbackMessage = message;
            this.feedbackUntilMillis = System.currentTimeMillis() + Math.max(0L, durationMillis);
        }

        public void clearFeedback() {
            this.feedbackMessage = null;
            this.feedbackUntilMillis = 0L;
        }

        public Component activeFeedback() {
            Component msg = this.feedbackMessage;
            if (msg != null && System.currentTimeMillis() < this.feedbackUntilMillis) {
                return msg;
            }
            return null;
        }

        public void setFeedbackDisplayed(boolean displayed) {
            this.feedbackDisplayed = displayed;
        }

        public boolean consumeFeedbackDisplayed() {
            boolean wasDisplayed = this.feedbackDisplayed;
            this.feedbackDisplayed = false;
            return wasDisplayed;
        }

        public BossBar timerBossBar() {
            return timerBossBar;
        }

        public void setTimerBossBar(BossBar timerBossBar) {
            this.timerBossBar = timerBossBar;
        }

        public ProfileProperty savedTextures() {
            return savedTextures;
        }

        public void setSavedTextures(ProfileProperty savedTextures) {
            this.savedTextures = savedTextures;
        }

        public void cancelTasks() {
            BukkitTask t1 = this.timeoutTask;
            if (t1 != null) {
                t1.cancel();
                this.timeoutTask = null;
            }
            BukkitTask t2 = this.promptTask;
            if (t2 != null) {
                t2.cancel();
                this.promptTask = null;
            }
        }
    }

    private final ConcurrentHashMap<UUID, PendingLoginContext> pendingContexts = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, AuthSession> sessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, UUID> onlineByUsernameLower = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicInteger> unauthCountByIp = new ConcurrentHashMap<>();
    private final Set<String> unauthUsernamesLower = ConcurrentHashMap.newKeySet();
    private final Set<UUID> allowedTeleports = ConcurrentHashMap.newKeySet();

    public void putPendingContext(PendingLoginContext context) {
        pendingContexts.put(context.uuid(), context);
    }

    public PendingLoginContext getPendingContext(UUID uuid) {
        return pendingContexts.get(uuid);
    }

    public PendingLoginContext removePendingContext(UUID uuid) {
        return pendingContexts.remove(uuid);
    }

    public boolean isUsernameOnline(String usernameLower) {
        return onlineByUsernameLower.containsKey(usernameLower);
    }

    public int getUnauthCountForIp(String ip) {
        AtomicInteger counter = unauthCountByIp.get(ip);
        return counter == null ? 0 : counter.get();
    }

    public AuthSession startSession(UUID uuid, String username, String ip, AuthPhase initialPhase, int timeoutSeconds) {
        AuthSession session = new AuthSession(uuid, username, ip, initialPhase, timeoutSeconds);
        sessions.put(uuid, session);
        onlineByUsernameLower.put(session.usernameLower(), uuid);
        unauthUsernamesLower.add(session.usernameLower());
        unauthCountByIp.computeIfAbsent(ip, ignored -> new AtomicInteger(0)).incrementAndGet();
        return session;
    }

    public void markAuthenticated(UUID uuid) {
        AuthSession session = sessions.get(uuid);
        if (session == null) {
            return;
        }
        if (session.phase() != AuthPhase.AUTHENTICATED) {
            session.setPhase(AuthPhase.AUTHENTICATED);
            session.clearPendingPasswordCandidate();
            session.clearFeedback();
            session.cancelTasks();
            session.endVerification();
            unauthUsernamesLower.remove(session.usernameLower());
            decrementUnauthIp(session.ip());
        }
    }

    public void removeSession(UUID uuid) {
        pendingContexts.remove(uuid);
        allowedTeleports.remove(uuid);
        AuthSession session = sessions.remove(uuid);
        if (session != null) {
            onlineByUsernameLower.remove(session.usernameLower(), uuid);
            session.clearPendingPasswordCandidate();
            session.clearFeedback();
            session.cancelTasks();
            if (session.phase() != AuthPhase.AUTHENTICATED) {
                unauthUsernamesLower.remove(session.usernameLower());
                decrementUnauthIp(session.ip());
            }
        }
    }

    private void decrementUnauthIp(String ip) {
        unauthCountByIp.computeIfPresent(ip, (k, counter) -> {
            int val = counter.decrementAndGet();
            return val <= 0 ? null : counter;
        });
    }

    public AuthSession getSession(UUID uuid) {
        return sessions.get(uuid);
    }

    public boolean isAuthenticated(UUID uuid) {
        AuthSession session = sessions.get(uuid);
        return session != null && session.phase() == AuthPhase.AUTHENTICATED;
    }

    public boolean isUnauthenticated(UUID uuid) {
        AuthSession session = sessions.get(uuid);
        return session != null && session.phase() != AuthPhase.AUTHENTICATED;
    }

    public Set<String> getUnauthUsernamesLower() {
        return unauthUsernamesLower;
    }

    public void allowTeleport(UUID uuid) {
        allowedTeleports.add(uuid);
    }

    public boolean consumeAllowedTeleport(UUID uuid) {
        return allowedTeleports.remove(uuid);
    }
}
