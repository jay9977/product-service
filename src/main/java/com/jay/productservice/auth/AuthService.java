package com.jay.productservice.auth;

import com.jay.productservice.auth.dto.LoginRequest;
import com.jay.productservice.auth.dto.RegisterRequest;
import com.jay.productservice.auth.dto.TokenResponse;
import com.jay.productservice.auth.dto.UserResponse;
import com.jay.productservice.common.DuplicateResourceException;
import com.jay.productservice.security.JwtService;
import com.jay.productservice.user.Role;
import com.jay.productservice.user.User;
import com.jay.productservice.user.UserRepository;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;

    public AuthService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       AuthenticationManager authenticationManager,
                       JwtService jwtService,
                       RefreshTokenService refreshTokenService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
    }

    @Transactional
    public UserResponse register(RegisterRequest request) {
        if (userRepository.existsByUsername(request.username())) {
            throw new DuplicateResourceException("Username '%s' is already taken".formatted(request.username()));
        }

        User user = new User(request.username(), passwordEncoder.encode(request.password()), Role.USER);
        return UserResponse.from(userRepository.save(user));
    }

    @Transactional
    public TokenResponse login(LoginRequest request) {
        // Delegating to the AuthenticationManager keeps password comparison,
        // the disabled-account check and timing behaviour in one place.
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.username(), request.password()));

        User user = userRepository.findByUsername(request.username())
                .orElseThrow(() -> new UsernameNotFoundException("Unknown user: " + request.username()));

        return issueTokens(user);
    }

    @Transactional
    public TokenResponse refresh(String refreshToken) {
        RefreshTokenService.RotationResult result = refreshTokenService.rotate(refreshToken);

        return TokenResponse.bearer(
                jwtService.generateAccessToken(result.user()),
                result.refreshToken(),
                jwtService.accessTokenTtlSeconds());
    }

    @Transactional
    public void logout(String refreshToken) {
        refreshTokenService.revoke(refreshToken);
    }

    private TokenResponse issueTokens(User user) {
        return TokenResponse.bearer(
                jwtService.generateAccessToken(user),
                refreshTokenService.issue(user),
                jwtService.accessTokenTtlSeconds());
    }
}
