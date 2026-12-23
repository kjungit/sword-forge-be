package com.swordforge.application.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Access tokens: {@code base64url(userId|expiresEpochSeconds).base64url(HMAC-SHA256)} signed with
 * {@code app.auth.token-secret} (env APP_AUTH_TOKEN_SECRET). Without a secret a random one is made at start
 * (tokens then end with the process; set it in production). Refresh tokens are random and stored hashed.
 */
@Service
public class TokenService {

    private static final Logger log = LoggerFactory.getLogger(TokenService.class);
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64D = Base64.getUrlDecoder();

    private final byte[] secret;
    private final long accessSeconds;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public TokenService(@Value("${app.auth.token-secret:}") String secret,
                        @Value("${app.auth.access-token-seconds:3600}") long accessSeconds,
                        @Value("${app.auth.require-secret:false}") boolean requireSecret,
                        Clock clock) {
        if ((secret == null || secret.isBlank()) && requireSecret) {
            throw new IllegalStateException("APP_AUTH_TOKEN_SECRET (app.auth.token-secret) is required in this profile");
        }
        if (secret == null || secret.isBlank()) {
            byte[] generated = new byte[32];
            random.nextBytes(generated);
            this.secret = generated;
            log.warn("app.auth.token-secret is not set: a random secret is used and tokens end with this process");
        } else {
            if (secret.length() < 32) {
                throw new IllegalStateException("app.auth.token-secret must be at least 32 characters");
            }
            this.secret = secret.getBytes(StandardCharsets.UTF_8);
        }
        this.accessSeconds = accessSeconds;
        this.clock = clock;
    }

    public long accessSeconds() {
        return accessSeconds;
    }

    public String issueAccess(String userId) {
        long expires = clock.instant().getEpochSecond() + accessSeconds;
        String payload = B64.encodeToString((userId + "|" + expires).getBytes(StandardCharsets.UTF_8));
        return payload + "." + B64.encodeToString(sign(payload));
    }

    /** The user id of a valid, unexpired access token, or null. */
    public String verifyAccess(String token) {
        if (token == null) {
            return null;
        }
        int dot = token.indexOf('.');
        if (dot <= 0 || dot == token.length() - 1) {
            return null;
        }
        String payload = token.substring(0, dot);
        byte[] signature;
        try {
            signature = B64D.decode(token.substring(dot + 1));
        } catch (IllegalArgumentException ex) {
            return null;
        }
        if (!MessageDigest.isEqual(sign(payload), signature)) {
            return null;
        }
        String decoded;
        try {
            decoded = new String(B64D.decode(payload), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return null;
        }
        int bar = decoded.lastIndexOf('|');
        if (bar <= 0) {
            return null;
        }
        try {
            long expires = Long.parseLong(decoded.substring(bar + 1));
            if (Instant.ofEpochSecond(expires).isBefore(clock.instant())) {
                return null;
            }
        } catch (NumberFormatException ex) {
            return null;
        }
        return decoded.substring(0, bar);
    }

    public String newRefreshToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return B64.encodeToString(bytes);
    }

    public static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private byte[] sign(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(payload.getBytes(StandardCharsets.US_ASCII));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
