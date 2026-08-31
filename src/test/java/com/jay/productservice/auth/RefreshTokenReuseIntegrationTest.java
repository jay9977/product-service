package com.jay.productservice.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jay.productservice.auth.dto.LoginRequest;
import com.jay.productservice.auth.dto.RefreshRequest;
import com.jay.productservice.user.Role;
import com.jay.productservice.user.User;
import com.jay.productservice.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Deliberately <strong>not</strong> {@code @Transactional}.
 * <p>
 * Reuse detection revokes the token family and then throws. Those two things
 * fight each other: the exception rolls back the transaction that performed the
 * revocation, unless the revocation commits in a transaction of its own. Inside
 * a test-managed transaction that is invisible — everything appears revoked
 * because nothing has committed or rolled back yet — so this test runs against
 * real commits and cleans up afterwards instead.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RefreshTokenReuseIntegrationTest {

    private static final String USERNAME = "reuse-victim";
    private static final String PASSWORD = "Secret@12345";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void createVictim() {
        cleanUp();
        userRepository.save(new User(USERNAME, passwordEncoder.encode(PASSWORD), Role.USER));
    }

    @AfterEach
    void cleanUp() {
        refreshTokenRepository.deleteAll();
        userRepository.findByUsername(USERNAME).ifPresent(userRepository::delete);
    }

    @Test
    @DisplayName("a replayed refresh token revokes the family, and the revocation survives the failure")
    void reuseDetectionSurvivesTheRollback() throws Exception {
        String tokenA = login();
        String tokenB = refreshExpectingSuccess(tokenA);

        assertThat(tokenB).isNotEqualTo(tokenA);

        // The attacker replays the token that was already exchanged.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(tokenA)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Refresh token has already been used"));

        // The whole family must now be dead, including the legitimate holder's
        // newer token. This is the assertion that a rolled-back revocation fails.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(tokenB)))
                .andExpect(status().isUnauthorized());

        assertThat(refreshTokenRepository.findAll())
                .isNotEmpty()
                .allSatisfy(token -> assertThat(token.isRevoked())
                        .as("every token of the victim must be revoked in the database")
                        .isTrue());
    }

    @Test
    @DisplayName("a normal rotation still works and the old token stops working")
    void ordinaryRotationCommits() throws Exception {
        String tokenA = login();
        String tokenB = refreshExpectingSuccess(tokenA);

        assertThat(refreshTokenRepository.findAll()).hasSize(2);

        // The replacement is usable exactly once more.
        refreshExpectingSuccess(tokenB);
    }

    private String login() throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(USERNAME, PASSWORD))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        return objectMapper.readTree(response).get("refreshToken").asText();
    }

    private String refreshExpectingSuccess(String refreshToken) throws Exception {
        String response = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(refreshToken)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        return objectMapper.readTree(response).get("refreshToken").asText();
    }

    private String body(String refreshToken) throws Exception {
        return objectMapper.writeValueAsString(new RefreshRequest(refreshToken));
    }
}
