package com.jay.productservice.config;

import com.jay.productservice.user.Role;
import com.jay.productservice.user.User;
import com.jay.productservice.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Creates the first ADMIN account so a fresh database is usable, because
 * self-registration deliberately only ever grants the USER role.
 * <p>
 * The credentials come from configuration rather than a seed migration: a
 * password hash committed to git is a password everybody has.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final BootstrapProperties properties;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AdminBootstrap(BootstrapProperties properties,
                          UserRepository userRepository,
                          PasswordEncoder passwordEncoder) {
        this.properties = properties;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.enabled()) {
            return;
        }
        if (!StringUtils.hasText(properties.password())) {
            log.warn("Admin bootstrap is enabled but no password is configured; skipping");
            return;
        }
        if (userRepository.existsByUsername(properties.username())) {
            return;
        }

        userRepository.save(new User(
                properties.username(),
                passwordEncoder.encode(properties.password()),
                Role.ADMIN));

        log.info("Created bootstrap admin account '{}'", properties.username());
    }
}
