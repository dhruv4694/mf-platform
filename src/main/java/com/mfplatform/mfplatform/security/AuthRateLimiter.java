package com.mfplatform.mfplatform.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * In-memory token-bucket limits for the public auth endpoints.
 *
 * SINGLE INSTANCE ONLY:
 * Buckets live in this JVM — they reset on restart and aren't shared between
 * instances. Running more than one instance would mean moving them to Redis
 * (Bucket4j has a distributed backend for this).
 *
 * BOUNDED MEMORY:
 * Per-caller buckets are held in size-capped Caffeine caches. When a cache is
 * full, entries are evicted and those callers start again with a full bucket.
 * expireAfterAccess equals the refill period, so expiry never loosens a limit:
 * a bucket idle that long has fully refilled anyway.
 */
@Component
public class AuthRateLimiter {

    static final Duration LOGIN_IP_PERIOD = Duration.ofMinutes(1);
    static final Duration LOGIN_USERNAME_PERIOD = Duration.ofMinutes(15);
    static final Duration SIGNUP_PERIOD = Duration.ofHours(1);

    private static final int MAX_KEY_LENGTH = 64;

    private final int loginPerIp;
    private final int loginFailuresPerUsername;
    private final int signupPerIp;

    private final Cache<String, Bucket> loginByIp;
    private final Cache<String, Bucket> loginByUsername;
    private final Cache<String, Bucket> signupByIp;
    private final Bucket signupGlobal;

    public AuthRateLimiter(
            @Value("${app.rate-limit.login-per-ip:5}") int loginPerIp,
            @Value("${app.rate-limit.login-failures-per-username:10}") int loginFailuresPerUsername,
            @Value("${app.rate-limit.signup-per-ip:10}") int signupPerIp,
            @Value("${app.rate-limit.signup-global:100}") int signupGlobal,
            @Value("${app.rate-limit.max-tracked-keys:10000}") long maxTrackedKeys) {
        this.loginPerIp = loginPerIp;
        this.loginFailuresPerUsername = loginFailuresPerUsername;
        this.signupPerIp = signupPerIp;
        this.loginByIp = cache(LOGIN_IP_PERIOD, maxTrackedKeys);
        this.loginByUsername = cache(LOGIN_USERNAME_PERIOD, maxTrackedKeys);
        this.signupByIp = cache(SIGNUP_PERIOD, maxTrackedKeys);
        this.signupGlobal = bucket(signupGlobal, SIGNUP_PERIOD);
    }

    public void checkLogin(String clientIp) {
        consume(loginByIp.get(key(clientIp), k -> bucket(loginPerIp, LOGIN_IP_PERIOD)));
    }

    /** Per-IP first, so one caller can't drain the global allowance past its own limit. */
    public void checkSignup(String clientIp) {
        consume(signupByIp.get(key(clientIp), k -> bucket(signupPerIp, SIGNUP_PERIOD)));
        consume(signupGlobal);
    }

    /**
     * Takes a token before the password is checked, so parallel guesses can't
     * all slip through. A successful login gives it back via
     * {@link #loginSucceeded}, so only failures count against the account.
     */
    public void checkUsername(String username) {
        consume(usernameBucket(username));
    }

    public void loginSucceeded(String username) {
        usernameBucket(username).addTokens(1);
    }

    private Bucket usernameBucket(String username) {
        return loginByUsername.get(key(username.toLowerCase(Locale.ROOT)),
                k -> bucket(loginFailuresPerUsername, LOGIN_USERNAME_PERIOD));
    }

    /** Keys come from the request, so cap their length — they take up heap too. */
    private static String key(String raw) {
        return raw.length() <= MAX_KEY_LENGTH ? raw : raw.substring(0, MAX_KEY_LENGTH);
    }

    private static Cache<String, Bucket> cache(Duration period, long maxSize) {
        return Caffeine.newBuilder().maximumSize(maxSize).expireAfterAccess(period).build();
    }

    private static Bucket bucket(int capacity, Duration period) {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(capacity).refillGreedy(capacity, period))
                .build();
    }

    private static void consume(Bucket bucket) {
        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        if (!probe.isConsumed()) {
            // Round up — "try again in 0 seconds" would be wrong
            long seconds = TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()) + 1;
            throw new RateLimitExceededException(seconds);
        }
    }
}
