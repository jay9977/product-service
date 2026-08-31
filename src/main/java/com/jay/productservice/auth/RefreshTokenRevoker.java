package com.jay.productservice.auth;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Revokes a user's refresh tokens in a transaction of its own.
 * <p>
 * Reuse detection has to revoke the family and then fail the request. If both
 * happened in one transaction the exception would roll the revocation back,
 * leaving the stolen tokens alive — the opposite of what the check is for.
 * REQUIRES_NEW commits the revocation independently, so it survives.
 * <p>
 * This lives in its own bean because Spring's transaction proxy only applies to
 * calls that arrive from outside the bean; a self-invocation would silently run
 * in the caller's transaction and reintroduce the bug.
 */
@Component
class RefreshTokenRevoker {

    private final RefreshTokenRepository refreshTokenRepository;

    RefreshTokenRevoker(RefreshTokenRepository refreshTokenRepository) {
        this.refreshTokenRepository = refreshTokenRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    int revokeAllForUser(Long userId) {
        return refreshTokenRepository.revokeAllForUser(userId, Instant.now());
    }
}
