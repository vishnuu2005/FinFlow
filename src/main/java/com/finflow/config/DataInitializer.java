package com.finflow.config;

import com.finflow.entity.User;
import com.finflow.enums.Role;
import com.finflow.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Slf4j
@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${finflow.bootstrap.admin-enabled:true}")
    private boolean adminEnabled;

    @Value("${finflow.bootstrap.admin-username:admin}")
    private String adminUsername;

    @Value("${finflow.bootstrap.admin-email:admin@finflow.local}")
    private String adminEmail;

    @Value("${finflow.bootstrap.admin-password:Admin@12345}")
    private String adminPassword;

    @Override
    public void run(String... args) {
        if (!adminEnabled) {
            return;
        }
        String normalizedUsername = adminUsername.trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByUsername(normalizedUsername)) {
            return;
        }
        User admin = User.builder()
                .username(normalizedUsername)
                .email(adminEmail.trim().toLowerCase(Locale.ROOT))
                .password(passwordEncoder.encode(adminPassword))
                .fullName("FinFlow System Administrator")
                .role(Role.ADMIN)
                .enabled(true)
                .build();
        userRepository.save(admin);
        log.info("Bootstrapped default ADMIN account: {}", normalizedUsername);
    }
}
