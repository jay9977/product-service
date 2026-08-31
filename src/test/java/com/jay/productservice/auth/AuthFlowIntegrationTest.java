package com.jay.productservice.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.jay.productservice.IntegrationTestSupport;
import com.jay.productservice.auth.dto.LoginRequest;
import com.jay.productservice.auth.dto.RefreshRequest;
import com.jay.productservice.auth.dto.RegisterRequest;
import com.jay.productservice.user.Role;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthFlowIntegrationTest extends IntegrationTestSupport {

    private static final String PASSWORD = "Secret@12345";

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Test
    @DisplayName("registration creates a USER account and never returns the password")
    void registersNewAccount() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new RegisterRequest("newcomer", PASSWORD))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("newcomer"))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        assertThat(userRepository.findByUsername("newcomer"))
                .get()
                .satisfies(user -> assertThat(user.getPasswordHash())
                        .as("password must be stored as a BCrypt hash")
                        .startsWith("$2")
                        .isNotEqualTo(PASSWORD));
    }

    @Test
    void rejectsADuplicateUsername() throws Exception {
        createUser("taken", PASSWORD, Role.USER);

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new RegisterRequest("taken", PASSWORD))))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsAWeakPasswordAtRegistration() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new RegisterRequest("newcomer", "short"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("password"));
    }

    @Test
    void loginReturnsATokenPair() throws Exception {
        createUser("alice", PASSWORD, Role.USER);

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new LoginRequest("alice", PASSWORD))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresInSeconds").value(900));
    }

    @Test
    @DisplayName("a wrong password gives the same vague message as an unknown user")
    void doesNotLeakWhetherAUsernameExists() throws Exception {
        createUser("alice", PASSWORD, Role.USER);

        String wrongPassword = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new LoginRequest("alice", "Wrong@12345"))))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        String unknownUser = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new LoginRequest("nobody", "Wrong@12345"))))
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        assertThat(objectMapper.readTree(wrongPassword).get("message").asText())
                .isEqualTo(objectMapper.readTree(unknownUser).get("message").asText())
                .isEqualTo("Invalid username or password");
    }

    @Test
    @DisplayName("refreshing rotates the token: a fresh pair is issued and the old one dies")
    void rotatesRefreshToken() throws Exception {
        createUser("alice", PASSWORD, Role.USER);
        JsonNode firstPair = login("alice", PASSWORD);
        String firstRefresh = firstPair.get("refreshToken").asText();

        String secondBody = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new RefreshRequest(firstRefresh))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        String secondRefresh = objectMapper.readTree(secondBody).get("refreshToken").asText();
        assertThat(secondRefresh).isNotEqualTo(firstRefresh);

        // The new access token must actually work against a protected endpoint.
        String newAccess = objectMapper.readTree(secondBody).get("accessToken").asText();
        mockMvc.perform(get("/api/v1/products").header(HttpHeaders.AUTHORIZATION, bearer(newAccess)))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("replaying a rotated refresh token is refused and kills the whole family")
    void detectsRefreshTokenReuse() throws Exception {
        createUser("alice", PASSWORD, Role.USER);
        String firstRefresh = login("alice", PASSWORD).get("refreshToken").asText();

        String secondBody = mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new RefreshRequest(firstRefresh))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String secondRefresh = objectMapper.readTree(secondBody).get("refreshToken").asText();

        // An attacker replays the token that was already exchanged.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new RefreshRequest(firstRefresh))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Refresh token has already been used"));

        // The legitimate holder's newer token was revoked by that detection too.
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new RefreshRequest(secondRefresh))))
                .andExpect(status().isUnauthorized());

        assertThat(refreshTokenRepository.findAll())
                .isNotEmpty()
                .allSatisfy(token -> assertThat(token.isRevoked()).isTrue());
    }

    @Test
    void rejectsAnUnknownRefreshToken() throws Exception {
        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new RefreshRequest("never-issued"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Refresh token is not recognised"));
    }

    @Test
    void logoutRevokesTheRefreshToken() throws Exception {
        createUser("alice", PASSWORD, Role.USER);
        String refreshToken = login("alice", PASSWORD).get("refreshToken").asText();

        mockMvc.perform(post("/api/v1/auth/logout")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new RefreshRequest(refreshToken))))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new RefreshRequest(refreshToken))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("the refresh token is stored only as a hash, never in the clear")
    void storesRefreshTokensHashed() throws Exception {
        createUser("alice", PASSWORD, Role.USER);
        String refreshToken = login("alice", PASSWORD).get("refreshToken").asText();

        assertThat(refreshTokenRepository.findAll())
                .isNotEmpty()
                .allSatisfy(stored -> assertThat(stored.getTokenHash())
                        .hasSize(64)
                        .isNotEqualTo(refreshToken));
    }
}
