package dev.authenticator.crypto;

import com.password4j.Argon2Function;
import com.password4j.Hash;
import com.password4j.Password;
import com.password4j.types.Argon2;

import java.security.SecureRandom;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class PasswordHasher {

    private final Argon2Function argon2;
    private final int saltLength;
    private final SecureRandom secureRandom;
    private final ExecutorService executor;

    public PasswordHasher(int memoryKib, int iterations, int parallelism, int outputLength, int saltLength, int maxConcurrentHashes) {
        this.argon2 = Argon2Function.getInstance(memoryKib, iterations, parallelism, outputLength, Argon2.ID);
        this.saltLength = saltLength;
        this.secureRandom = new SecureRandom();
        AtomicInteger threadCounter = new AtomicInteger(1);
        this.executor = Executors.newFixedThreadPool(maxConcurrentHashes, r -> {
            Thread t = new Thread(r, "Authenticator-Crypto-" + threadCounter.getAndIncrement());
            t.setDaemon(true);
            return t;
        });
    }

    public String hash(String plainPassword) {
        Objects.requireNonNull(plainPassword, "plainPassword");
        byte[] salt = new byte[saltLength];
        secureRandom.nextBytes(salt);
        Hash result = Password.hash(plainPassword)
                .addSalt(salt)
                .with(argon2);
        return result.getResult();
    }

    public boolean verify(String plainPassword, String storedHash) {
        if (plainPassword == null || storedHash == null || storedHash.isBlank()) {
            return false;
        }
        try {
            return Password.check(plainPassword, storedHash).with(argon2);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    public CompletableFuture<String> hashAsync(String plainPassword) {
        return CompletableFuture.supplyAsync(() -> hash(plainPassword), executor);
    }

    public CompletableFuture<Boolean> verifyAsync(String plainPassword, String storedHash) {
        return CompletableFuture.supplyAsync(() -> verify(plainPassword, storedHash), executor);
    }

    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException ex) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
