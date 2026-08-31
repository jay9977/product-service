package com.jay.productservice.auth;

import com.jay.productservice.config.JwtProperties;
import com.jay.productservice.user.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Issues and rotates refresh tokens.
 * <p>
 * Refresh tokens are opaque random strings rather than JWTs: a JWT stays valid
 * until it expires, whereas an opaque token can be revoked the moment it is
 * used, which is what makes rotation meaningful.
 */
@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private static final int TOKEN_BYTES = 64;

    private final RefreshTokenRepository refreshTokenRepository;
    private final RefreshTokenRevoker refreshTokenRevoker;
    private final JwtProperties jwtProperties;
    private final SecureRandom secureRandom = new SecureRandom();

    public RefreshTokenService(RefreshTokenRepository refreshTokenRepository,
                               RefreshTokenRevoker refreshTokenRevoker,
                               JwtProperties jwtProperties) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.refreshTokenRevoker = refreshTokenRevoker;
        this.jwtProperties = jwtProperties;
    }

    @Transactional
    public String issue(User user) {
        String rawToken = randomToken();
        Instant expiry = Instant.now().plus(jwtProperties.refreshTokenTtl());

        refreshTokenRepository.save(new RefreshToken(hash(rawToken), user, expiry));
        return rawToken;
    }

    /**
     * Consumes a refresh token and issues a replacement.
     * <p>
     * A token that has already been rotated away is treated as a stolen
     * credential: the whole family is revoked, which logs the real user out and
     * makes the theft visible rather than silent.
     */
    @Transactional
    public RotationResult rotate(String rawToken) {
        RefreshToken stored = refreshTokenRepository.findByTokenHash(hash(rawToken))
                .orElseThrow(() -> new InvalidRefreshTokenException("Refresh token is not recognised"));

        if (stored.isRevoked()) {
            // Read the owner before the bulk update, which detaches these entities.
            User owner = stored.getUser();
            String username = owner.getUsername();

            // Committed in its own transaction: the exception thrown below rolls
            // this one back, which would otherwise undo the revocation entirely.
            int revoked = refreshTokenRevoker.revokeAllForUser(owner.getId());
            log.warn("Replay of a revoked refresh token for user '{}'; revoked {} active token(s)",
                    username, revoked);
            throw new InvalidRefreshTokenException("Refresh token has already been used");
        }

        if (stored.isExpired()) {
            throw new InvalidRefreshTokenException("Refresh token has expired");
        }

        stored.revoke();
        User user = stored.getUser();
        return new RotationResult(user, issue(user));
    }

    @Transactional
    public void revoke(String rawToken) {
        refreshTokenRepository.findByTokenHash(hash(rawToken)).ifPresent(RefreshToken::revoke);
    }

    @Transactional
    public void revokeAllForUser(User user) {
        refreshTokenRepository.revokeAllForUser(user.getId(), Instant.now());
    }

    /** Keeps the table from growing without bound once tokens are long past use. */
    @Scheduled(cron = "${app.jwt.cleanup-cron:0 0 3 * * *}")
    @Transactional
    public void purgeExpiredTokens() {
        int deleted = refreshTokenRepository.deleteExpiredBefore(Instant.now().minus(Duration.ofDays(7)));
        if (deleted > 0) {
            log.info("Purged {} expired refresh token(s)", deleted);
        }
    }

    private String randomToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hash(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required but unavailable", e);
        }
    }

    public record RotationResult(User user, String refreshToken) {
    }
}
