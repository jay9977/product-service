package com.jay.productservice.config;

import com.jay.productservice.user.Role;
import com.jay.productservice.user.User;
import com.jay.productservice.user.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AdminBootstrapTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    private AdminBootstrap bootstrapWith(BootstrapProperties properties) {
        return new AdminBootstrap(properties, userRepository, passwordEncoder);
    }

    @Test
    @DisplayName("nothing happens at all when the bootstrap is switched off")
    void doesNothingWhenDisabled() {
        bootstrapWith(new BootstrapProperties(false, "admin", "Admin@12345")).run(null);

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    @DisplayName("an enabled bootstrap with no password refuses to create an account")
    void doesNothingWhenPasswordIsMissing() {
        bootstrapWith(new BootstrapProperties(true, "admin", "")).run(null);

        verify(userRepository, never()).save(any());
    }

    @Test
    void doesNotOverwriteAnExistingAdmin() {
        when(userRepository.existsByUsername("admin")).thenReturn(true);

        bootstrapWith(new BootstrapProperties(true, "admin", "Admin@12345")).run(null);

        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("the account is created with the ADMIN role and an encoded password")
    void createsAdminAccountWhenAbsent() {
        when(userRepository.existsByUsername("admin")).thenReturn(false);
        when(passwordEncoder.encode("Admin@12345")).thenReturn("encoded-hash");

        bootstrapWith(new BootstrapProperties(true, "admin", "Admin@12345")).run(null);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());

        assertThat(captor.getValue().getUsername()).isEqualTo("admin");
        assertThat(captor.getValue().getRole()).isEqualTo(Role.ADMIN);
        assertThat(captor.getValue().getPasswordHash()).isEqualTo("encoded-hash");
    }
}
