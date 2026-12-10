package com.swordforge.application.auth;

import com.swordforge.application.save.PlayerSaveService;
import com.swordforge.domain.auth.PlayerAccountEntity;
import com.swordforge.domain.auth.PlayerAccountRepository;
import com.swordforge.domain.auth.RefreshTokenEntity;
import com.swordforge.domain.auth.RefreshTokenRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Player login (출시 전, 2026-12-11): a guest account per install, an access token (1 h) and a refresh token
 * (180 days by default, rotated on every refresh; a guest has no other way back in). Google and Apple sign-in link to the same account later; their endpoints
 * answer "not configured" until the client ids are set.
 */
@Service
public class AuthService {

    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz234567";

    private final PlayerAccountRepository accountRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final TokenService tokenService;
    private final PlayerSaveService playerSaveService;
    private final Clock clock;
    private final long refreshDays;
    private final SecureRandom random = new SecureRandom();

    public AuthService(PlayerAccountRepository accountRepository, RefreshTokenRepository refreshTokenRepository,
                       TokenService tokenService, PlayerSaveService playerSaveService, Clock clock,
                       @Value("${app.auth.refresh-token-days:180}") long refreshDays) {
        this.accountRepository = accountRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.tokenService = tokenService;
        this.playerSaveService = playerSaveService;
        this.clock = clock;
        this.refreshDays = refreshDays;
    }

    /** A new guest account with its first save. The device id is only recorded (hashed), never a credential. */
    @Transactional
    public Tokens guest(String deviceId) {
        String userId = "g_" + randomId(20);
        Instant now = clock.instant();
        accountRepository.save(new PlayerAccountEntity(userId, "guest",
                deviceId == null || deviceId.isBlank() ? null : TokenService.hash(deviceId), now));
        playerSaveService.getOrCreate(userId);
        return issue(userId);
    }

    /** A valid refresh token for new tokens; the old refresh token stops working. */
    @Transactional
    public Tokens refresh(String refreshToken) {
        RefreshTokenEntity entity = refreshTokenRepository.findById(TokenService.hash(refreshToken))
                .orElseThrow(() -> new IllegalArgumentException("invalid refresh token"));
        if (entity.isRevoked() || entity.getExpiresAt().isBefore(clock.instant())) {
            throw new IllegalArgumentException("invalid refresh token");
        }
        entity.revoke();
        refreshTokenRepository.save(entity);
        accountRepository.findById(entity.getUserId()).ifPresent(account -> {
            account.setLastLoginAt(clock.instant());
            accountRepository.save(account);
        });
        return issue(entity.getUserId());
    }

    @Transactional
    public void logout(String refreshToken) {
        refreshTokenRepository.findById(TokenService.hash(refreshToken)).ifPresent(entity -> {
            entity.revoke();
            refreshTokenRepository.save(entity);
        });
    }

    public void link(String provider) {
        throw new IllegalArgumentException(provider + " sign-in is not configured yet");
    }

    private Tokens issue(String userId) {
        String refresh = tokenService.newRefreshToken();
        Instant now = clock.instant();
        refreshTokenRepository.save(new RefreshTokenEntity(TokenService.hash(refresh), userId,
                now.plus(Duration.ofDays(refreshDays)), now));
        return new Tokens(userId, tokenService.issueAccess(userId), tokenService.accessSeconds(), refresh, refreshDays * 86400);
    }

    private String randomId(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    public record Tokens(String userId, String accessToken, long accessExpiresIn, String refreshToken, long refreshExpiresIn) {
    }
}
