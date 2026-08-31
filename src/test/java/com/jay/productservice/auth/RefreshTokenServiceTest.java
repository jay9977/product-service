package com.jay.productservice.auth;

import com.jay.productservice.config.JwtProperties;
import com.jay.productservice.user.Role;
import com.jay.productservice.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RefreshTokenServiceTest {

    @Mock
    private RefreshTokenRepository repository;

    private RefreshTokenService service;
    private User user;

    @BeforeEach
    void setUp() {
        JwtProperties properties = new JwtProperties(
                "a-signing-secret-long-enough-for-hs256-algorithm",
                "product-service",
                Duration.ofMinutes(15),
                Duration.ofDays(7));

        service = new RefreshTokenService(repository, properties);
        user = new User("alice", "hashed", Role.USER);
    }

    @Test
    @DisplayName("the raw token is returned to the caller but only its hash is stored")
    void storesOnlyTheHashOfTheIssuedToken() {
        when(repository.save(any(RefreshToken.class))).thenAnswer(call -> call.getArgument(0));

        String rawToken = service.issue(user);

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(repository).save(captor.capture());

        assertThat(rawToken).isNotBlank();
        assertThat(captor.getValue().getTokenHash())
                .hasSize(64)
                .isNotEqualTo(rawToken);
    }

    @Test
    void issuesADifferentTokenEveryTime() {
        when(repository.save(any(RefreshToken.class))).thenAnswer(call -> call.getArgument(0));

        assertThat(service.issue(user)).isNotEqualTo(service.issue(user));
    }

    @Test
    @DisplayName("rotation revokes the presented token and hands back a new one")
    void rotatesToken() {
        RefreshToken stored = storedTokenExpiringIn(Duration.ofDays(1));
        when(repository.findByTokenHash(any())).thenReturn(Optional.of(stored));
        when(repository.save(any(RefreshToken.class))).thenAnswer(call -> call.getArgument(0));

        RefreshTokenService.RotationResult result = service.rotate("some-raw-token");

        assertThat(stored.isRevoked()).isTrue();
        assertThat(result.user()).isSameAs(user);
        assertThat(result.refreshToken()).isNotBlank();
    }

    @Test
    @DisplayName("replaying an already-rotated token revokes every token of that user")
    void detectsTokenReuseAndRevokesTheWholeFamily() {
        RefreshToken stored = storedTokenExpiringIn(Duration.ofDays(1));
        stored.revoke();
        when(repository.findByTokenHash(any())).thenReturn(Optional.of(stored));

        assertThatThrownBy(() -> service.rotate("replayed-token"))
                .isInstanceOf(InvalidRefreshTokenException.class)
                .hasMessageContaining("already been used");

        verify(repository).revokeAllForUser(eq(user), any(Instant.class));
        verify(repository, never()).save(any(RefreshToken.class));
    }

    @Test
    void rejectsAnExpiredToken() {
        RefreshToken stored = storedTokenExpiringIn(Duration.ofDays(-1));
        when(repository.findByTokenHash(any())).thenReturn(Optional.of(stored));

        assertThatThrownBy(() -> service.rotate("expired-token"))
                .isInstanceOf(InvalidRefreshTokenException.class)
                .hasMessageContaining("expired");

        verify(repository, never()).save(any(RefreshToken.class));
    }

    @Test
    void rejectsATokenThatWasNeverIssued() {
        when(repository.findByTokenHash(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.rotate("made-up-token"))
                .isInstanceOf(InvalidRefreshTokenException.class)
                .hasMessageContaining("not recognised");
    }

    @Test
    void revokingAnUnknownTokenIsANoOp() {
        when(repository.findByTokenHash(any())).thenReturn(Optional.empty());

        service.revoke("made-up-token");

        verify(repository).findByTokenHash(any());
    }

    private RefreshToken storedTokenExpiringIn(Duration ttl) {
        return new RefreshToken("stored-hash", user, Instant.now().plus(ttl));
    }
}
