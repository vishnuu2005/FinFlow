package com.finflow.service;

import com.finflow.dto.request.LoginRequest;
import com.finflow.dto.request.RefreshTokenRequest;
import com.finflow.dto.request.RegisterRequest;
import com.finflow.dto.response.AuthResponse;
import com.finflow.dto.response.UserSummaryResponse;
import com.finflow.entity.RefreshToken;
import com.finflow.entity.User;
import com.finflow.enums.Role;
import com.finflow.exception.DuplicateResourceException;
import com.finflow.repository.UserRepository;
import com.finflow.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final RateLimitService rateLimitService;
    private final TokenBlacklistService tokenBlacklistService;
    private final AuditLogService auditLogService;

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String normalizedUsername = request.getUsername().trim().toLowerCase(Locale.ROOT);
        String normalizedEmail = request.getEmail().trim().toLowerCase(Locale.ROOT);

        if (userRepository.existsByUsername(normalizedUsername)) {
            throw new DuplicateResourceException("Username is already taken");
        }
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new DuplicateResourceException("Email is already registered");
        }

        User user = User.builder()
                .username(normalizedUsername)
                .email(normalizedEmail)
                .password(passwordEncoder.encode(request.getPassword()))
                .fullName(request.getFullName().trim())
                .role(Role.CUSTOMER)
                .enabled(true)
                .build();

        User savedUser = userRepository.save(user);
        auditLogService.logSecurityEvent("USER_REGISTERED", savedUser.getUsername(), "Role=CUSTOMER");
        return buildAuthResponse(savedUser);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        String identifier = request.getUsername().trim().toLowerCase(Locale.ROOT);
        rateLimitService.checkLoginRateLimit(identifier);

        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(identifier, request.getPassword())
            );
        } catch (BadCredentialsException ex) {
            rateLimitService.recordFailedLogin(identifier);
            auditLogService.logSecurityEvent("LOGIN_FAILED", identifier, "Invalid credentials");
            throw ex;
        }

        rateLimitService.resetLoginAttempts(identifier);

        User user = userRepository.findByUsername(identifier)
                .or(() -> userRepository.findByEmail(identifier))
                .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));

        auditLogService.logSecurityEvent("LOGIN_SUCCESS", user.getUsername(), "JWT issued");
        return buildAuthResponse(user);
    }

    @Transactional
    public AuthResponse refreshToken(RefreshTokenRequest request) {
        RefreshToken rotated = refreshTokenService.verifyAndRotate(request.getRefreshToken().trim());
        User user = rotated.getUser();
        String accessToken = jwtService.generateAccessToken(user);

        return AuthResponse.builder()
                .accessToken(accessToken)
                .refreshToken(rotated.getToken())
                .tokenType("Bearer")
                .expiresInSeconds(jwtService.getAccessExpirationMs() / 1000)
                .user(toUserSummary(user))
                .build();
    }

    @Transactional
    public void logout(String bearerHeader, String username) {
        if (bearerHeader != null && bearerHeader.startsWith("Bearer ")) {
            String token = bearerHeader.substring(7);
            if (jwtService.isTokenValid(token)) {
                tokenBlacklistService.blacklistToken(
                        jwtService.extractTokenId(token),
                        jwtService.extractExpiration(token)
                );
            }
        }
        userRepository.findByUsername(username).ifPresent(refreshTokenService::revokeAllForUser);
        auditLogService.logSecurityEvent("LOGOUT", username, "Session tokens revoked");
    }

    private AuthResponse buildAuthResponse(User user) {
        String accessToken = jwtService.generateAccessToken(user);
        RefreshToken refreshToken = refreshTokenService.createRefreshToken(user);

        return AuthResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken.getToken())
                .tokenType("Bearer")
                .expiresInSeconds(jwtService.getAccessExpirationMs() / 1000)
                .user(toUserSummary(user))
                .build();
    }

    public UserSummaryResponse toUserSummary(User user) {
        return UserSummaryResponse.builder()
                .id(user.getId())
                .username(user.getUsername())
                .email(user.getEmail())
                .fullName(user.getFullName())
                .role(user.getRole())
                .enabled(user.isEnabled())
                .createdAt(user.getCreatedAt())
                .build();
    }
}
