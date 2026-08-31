package com.jay.productservice.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

@Validated
@ConfigurationProperties(prefix = "app.jwt")
public record JwtProperties(

        @NotBlank
        String secret,

        @NotBlank
        String issuer,

        @NotNull
        Duration accessTokenTtl,

        @NotNull
        Duration refreshTokenTtl) {

    // Bean Validation has no built-in constraint for Duration, so the ordering
    // and sign rules are enforced here: a bad value fails the startup, not a
    // request at three in the morning.
    public JwtProperties {
        if (accessTokenTtl != null && (accessTokenTtl.isZero() || accessTokenTtl.isNegative())) {
            throw new IllegalArgumentException("app.jwt.access-token-ttl must be positive");
        }
        if (refreshTokenTtl != null && (refreshTokenTtl.isZero() || refreshTokenTtl.isNegative())) {
            throw new IllegalArgumentException("app.jwt.refresh-token-ttl must be positive");
        }
        if (accessTokenTtl != null && refreshTokenTtl != null
                && refreshTokenTtl.compareTo(accessTokenTtl) <= 0) {
            throw new IllegalArgumentException(
                    "app.jwt.refresh-token-ttl must be longer than app.jwt.access-token-ttl");
        }
    }
}
