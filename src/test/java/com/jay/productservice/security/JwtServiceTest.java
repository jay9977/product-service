package com.jay.productservice.security;

import com.jay.productservice.config.JwtProperties;
import com.jay.productservice.user.Role;
import com.jay.productservice.user.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.security.SignatureException;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "a-signing-secret-long-enough-for-hs256-algorithm";

    private final JwtService jwtService = new JwtService(properties(Duration.ofMinutes(15)));
    private final User user = new User("alice", "hashed", Role.ADMIN);

    private static JwtProperties properties(Duration accessTtl) {
        return new JwtProperties(SECRET, "product-service", accessTtl, Duration.ofDays(7));
    }

    @Test
    void issuesTokenCarryingSubjectIssuerAndRole() {
        Claims claims = jwtService.parse(jwtService.generateAccessToken(user));

        assertThat(claims.getSubject()).isEqualTo("alice");
        assertThat(claims.getIssuer()).isEqualTo("product-service");
        assertThat(claims.get(JwtService.ROLE_CLAIM, String.class)).isEqualTo("ADMIN");
        assertThat(claims.getId()).isNotBlank();
    }

    @Test
    void acceptsATokenItIssuedItself() {
        assertThat(jwtService.isValid(jwtService.generateAccessToken(user))).isTrue();
    }

    @Test
    void rejectsATokenSignedWithADifferentSecret() {
        JwtService other = new JwtService(new JwtProperties(
                "a-completely-different-secret-of-sufficient-length", "product-service",
                Duration.ofMinutes(15), Duration.ofDays(7)));

        String foreignToken = other.generateAccessToken(user);

        assertThat(jwtService.isValid(foreignToken)).isFalse();
        assertThatThrownBy(() -> jwtService.parse(foreignToken)).isInstanceOf(SignatureException.class);
    }

    @Test
    void rejectsAnExpiredToken() throws InterruptedException {
        JwtService shortLived = new JwtService(properties(Duration.ofMillis(1)));
        String expired = shortLived.generateAccessToken(user);
        Thread.sleep(50);

        assertThat(shortLived.isValid(expired)).isFalse();
        assertThatThrownBy(() -> shortLived.parse(expired)).isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    void refusesATtlOrderingThatMakesNoSense() {
        assertThatThrownBy(() -> new JwtProperties(
                SECRET, "product-service", Duration.ofDays(7), Duration.ofMinutes(15)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must be longer than");
    }

    @Test
    void rejectsGarbageInsteadOfThrowing() {
        assertThat(jwtService.isValid("not.a.jwt")).isFalse();
        assertThat(jwtService.isValid("")).isFalse();
    }

    @Test
    void refusesToStartWithATooShortSecret() {
        assertThatThrownBy(() -> new JwtService(new JwtProperties(
                "too-short", "product-service", Duration.ofMinutes(15), Duration.ofDays(7))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
    }
}
