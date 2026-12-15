package com.finflow.service;

import com.finflow.dto.request.LoginRequest;
import com.finflow.dto.request.RefreshTokenRequest;
import com.finflow.dto.request.RegisterRequest;
import com.finflow.dto.response.AuthResponse;
import com.finflow.entity.RefreshToken;
import com.finflow.entity.User;
import com.finflow.enums.Role;
import com.finflow.exception.DuplicateResourceException;
import com.finflow.exception.RateLimitExceededException;
import com.finflow.exception.TokenRefreshException;
import com.finflow.repository.UserRepository;
import com.finflow.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthenticationManager authenticationManager;
    @Mock
    private JwtService jwtService;
    @Mock
    private RefreshTokenService refreshTokenService;
    @Mock
    private RateLimitService rateLimitService;
    @Mock
    private TokenBlacklistService tokenBlacklistService;
    @Mock
    private AuditLogService auditLogService;

    @InjectMocks
    private AuthService authService;

    private User user;
    private RefreshToken refreshToken;

    @BeforeEach
    void setUp() {
        user = User.builder()
                .id(1L)
                .username("alice")
                .email("alice@finflow.local")
                .password("$2a$12$hashed")
                .fullName("Alice Johnson")
                .role(Role.CUSTOMER)
                .enabled(true)
                .build();

        refreshToken = RefreshToken.builder()
                .id(10L)
                .token("refresh-token-123")
                .user(user)
                .expiryDate(Instant.now().plusSeconds(3600))
                .revoked(false)
                .build();
    }

    @Test
    void register_Success() {
        RegisterRequest request = RegisterRequest.builder()
                .username("Alice")
                .email("ALICE@finflow.local")
                .password("StrongPass123!")
                .fullName("Alice Johnson")
                .build();

        when(userRepository.existsByUsername("alice")).thenReturn(false);
        when(userRepository.existsByEmail("alice@finflow.local")).thenReturn(false);
        when(passwordEncoder.encode("StrongPass123!")).thenReturn("$2a$12$hashed");
        when(userRepository.save(any(User.class))).thenReturn(user);
        when(jwtService.generateAccessToken(user)).thenReturn("jwt-access-token");
        when(jwtService.getAccessExpirationMs()).thenReturn(900000L);
        when(refreshTokenService.createRefreshToken(user)).thenReturn(refreshToken);

        AuthResponse response = authService.register(request);

        assertThat(response.getAccessToken()).isEqualTo("jwt-access-token");
        assertThat(response.getRefreshToken()).isEqualTo("refresh-token-123");
        assertThat(response.getUser().getUsername()).isEqualTo("alice");
        assertThat(response.getUser().getRole()).isEqualTo(Role.CUSTOMER);
    }

    @Test
    void register_DuplicateUsername_ThrowsConflict() {
        RegisterRequest request = RegisterRequest.builder()
                .username("alice")
                .email("alice@finflow.local")
                .password("StrongPass123!")
                .fullName("Alice Johnson")
                .build();

        when(userRepository.existsByUsername("alice")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(request))
                .isInstanceOf(DuplicateResourceException.class)
                .hasMessageContaining("Username is already taken");
    }

    @Test
    void login_InvalidCredentials_RecordsFailedAttempt() {
        LoginRequest request = new LoginRequest("alice", "wrongpass");
        when(authenticationManager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenThrow(new BadCredentialsException("Bad credentials"));

        assertThatThrownBy(() -> authService.login(request))
                .isInstanceOf(BadCredentialsException.class);

        verify(rateLimitService).checkLoginRateLimit("alice");
        verify(rateLimitService).recordFailedLogin("alice");
    }

    @Test
    void login_RateLimited_ThrowsRateLimitExceeded() {
        LoginRequest request = new LoginRequest("alice", "pass");
        doThrow(new RateLimitExceededException("Too many attempts"))
                .when(rateLimitService).checkLoginRateLimit("alice");

        assertThatThrownBy(() -> authService.login(request))
                .isInstanceOf(RateLimitExceededException.class);
    }

    @Test
    void login_Success_ResetsRateLimitAndIssuesTokens() {
        LoginRequest request = new LoginRequest("alice", "StrongPass123!");
        when(userRepository.findByUsername("alice")).thenReturn(Optional.of(user));
        when(jwtService.generateAccessToken(user)).thenReturn("jwt-access-token");
        when(jwtService.getAccessExpirationMs()).thenReturn(900000L);
        when(refreshTokenService.createRefreshToken(user)).thenReturn(refreshToken);

        AuthResponse response = authService.login(request);

        verify(rateLimitService).resetLoginAttempts("alice");
        assertThat(response.getAccessToken()).isEqualTo("jwt-access-token");
    }

    @Test
    void refreshToken_InvalidToken_PropagatesException() {
        when(refreshTokenService.verifyAndRotate("bad-token"))
                .thenThrow(new TokenRefreshException("Refresh token does not exist"));

        assertThatThrownBy(() -> authService.refreshToken(new RefreshTokenRequest("bad-token")))
                .isInstanceOf(TokenRefreshException.class);
    }
}
