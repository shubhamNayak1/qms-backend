package com.qms.module.user.service;

import com.qms.common.exception.AppException;
import com.qms.module.user.dto.request.LoginRequest;
import com.qms.module.user.dto.request.RefreshTokenRequest;
import com.qms.module.user.dto.response.TokenResponse;
import com.qms.module.user.entity.Permission;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import com.qms.module.user.entity.UserSession;
import com.qms.module.user.repository.UserRepository;
import com.qms.security.JwtTokenProvider;
import com.qms.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("AuthService")
class AuthServiceTest {

    @Mock private AuthenticationManager authenticationManager;
    @Mock private JwtTokenProvider      jwtTokenProvider;
    @Mock private UserRepository        userRepository;
    @Mock private PasswordEncoder       passwordEncoder;
    @Mock private com.qms.security.esign.SigningPassword signingPassword;
    // Phase 4 Stage 7I — new collaborators on the login happy-path.
    @Mock private com.qms.module.security.totp.service.TotpService totpService;
    @Mock private com.qms.module.security.device.service.DeviceRecognitionService deviceService;
    @Mock private com.qms.module.security.ipwhitelist.service.IpWhitelistService ipWhitelistService;

    @Mock private UserSessionService sessions;
    @Mock private com.qms.module.security.captcha.CaptchaService captcha;
    @Mock private com.qms.module.user.repository.PasswordPolicyRepository policies;
    @Mock private PasswordPolicyService passwordPolicyService;
    @Mock private com.qms.module.license.service.LicenseService licenseService;
    @InjectMocks
    private AuthService authService;

    private User activeUser;
    private UserPrincipal userPrincipal;

    @BeforeEach
    void setUp() {
        // Inject @Value fields
        LoginAttemptService attempts = new LoginAttemptService(userRepository, policies);
        ReflectionTestUtils.setField(attempts, "maxFailedAttempts", 5);
        ReflectionTestUtils.setField(attempts, "lockDurationMinutes", 30);
        ReflectionTestUtils.setField(authService, "loginAttempts", attempts);

        // Phase 4 Stage 7I — default happy-path stubs for the new
        // collaborators. Tests that want to assert the step-up / IP
        // gate can override these.
        lenient().when(ipWhitelistService.isAllowedPreAuth(any())).thenReturn(true);
        lenient().when(ipWhitelistService.isAllowed(any(), any(), any())).thenReturn(true);
        lenient().when(totpService.isEnabled(anyLong())).thenReturn(false);

        Role employeeRole = Role.builder().name("EMPLOYEE").displayName("Employee")
                .isSystemRole(false).permissions(Set.of()).build();

        activeUser = User.builder().username("john.doe").email("john.doe@company.com")
                .passwordHash("$2a$12$hashed").firstName("John").lastName("Doe")
                .isActive(true).isEmailVerified(true).failedLoginAttempts(0)
                .roles(new java.util.HashSet<>(Set.of(employeeRole)))
                .build();

        activeUser.setId(1L);
        userPrincipal = UserPrincipal.create(activeUser);
    }

    // ─────────────────────────────────────────────────────────
    @Nested
    @DisplayName("login()")
    class LoginTests {

        @Test
        @DisplayName("returns token response on valid credentials")
        void login_success() {
            LoginRequest req = new LoginRequest();
            req.setUsernameOrEmail("john.doe");
            req.setPassword("SecurePass@123");

            Authentication auth = mock(Authentication.class);
            when(auth.getPrincipal()).thenReturn(userPrincipal);
            when(userRepository.findByUsernameOrEmail("john.doe")).thenReturn(Optional.of(activeUser));
            when(authenticationManager.authenticate(any())).thenReturn(auth);
            when(licenseService.userHasActiveLicense(1L)).thenReturn(true);
            when(sessions.open(eq(1L), any(), any(), any()))
                    .thenReturn(UserSession.builder().sessionKey("s1").refreshKey("r1").build());
            when(jwtTokenProvider.generateAccessToken(userPrincipal, "s1")).thenReturn("access.token.here");
            when(jwtTokenProvider.generateRefreshToken(userPrincipal, "s1", "r1")).thenReturn("refresh.token.here");
            when(jwtTokenProvider.getAccessExpirySeconds()).thenReturn(900L);
            when(jwtTokenProvider.getRefreshExpirySeconds()).thenReturn(604800L);

            TokenResponse result = authService.login(req, mock(HttpServletRequest.class));

            assertThat(result.getAccessToken()).isEqualTo("access.token.here");
            assertThat(result.getRefreshToken()).isEqualTo("refresh.token.here");
            assertThat(result.getTokenType()).isEqualTo("Bearer");
            assertThat(result.getUserId()).isEqualTo(1L);
            verify(userRepository).resetLockout(1L);
            verify(userRepository).updateLastLoginAt(eq(1L), any());
        }

        @Test
        @DisplayName("increments failedLoginAttempts on bad credentials")
        void login_incrementsAttempts_onBadCredentials() {
            LoginRequest req = new LoginRequest();
            req.setUsernameOrEmail("john.doe");
            req.setPassword("WrongPassword");

            when(userRepository.findByUsernameOrEmail("john.doe")).thenReturn(Optional.of(activeUser));
            when(authenticationManager.authenticate(any()))
                    .thenThrow(new BadCredentialsException("Bad credentials"));

            assertThatThrownBy(() -> authService.login(req, mock(HttpServletRequest.class)))
                    .isInstanceOf(BadCredentialsException.class);

            verify(userRepository).save(argThat(u -> u.getFailedLoginAttempts() == 1 && u.getLockedUntil() == null));
        }

        @Test
        @DisplayName("locks account after max failed attempts")
        void login_locksAccount_afterMaxAttempts() {
            activeUser.setFailedLoginAttempts(4); // one more will trigger lock

            LoginRequest req = new LoginRequest();
            req.setUsernameOrEmail("john.doe");
            req.setPassword("WrongPassword");

            when(userRepository.findByUsernameOrEmail("john.doe")).thenReturn(Optional.of(activeUser));
            when(authenticationManager.authenticate(any()))
                    .thenThrow(new BadCredentialsException("Bad credentials"));

            assertThatThrownBy(() -> authService.login(req, mock(HttpServletRequest.class)))
                    .isInstanceOf(org.springframework.security.authentication.LockedException.class);

            verify(userRepository).save(argThat(u -> u.getLockedUntil() != null));
        }

        @Test
        @DisplayName("an expired lock starts a fresh count")
        void login_expiredLock_startsAgain() {
            activeUser.setFailedLoginAttempts(5);
            activeUser.setLockedUntil(java.time.LocalDateTime.now().minusMinutes(1));

            LoginRequest req = new LoginRequest();
            req.setUsernameOrEmail("john.doe");
            req.setPassword("WrongPassword");
            when(userRepository.findByUsernameOrEmail("john.doe")).thenReturn(Optional.of(activeUser));
            when(authenticationManager.authenticate(any()))
                    .thenThrow(new BadCredentialsException("Bad credentials"));

            assertThatThrownBy(() -> authService.login(req, mock(HttpServletRequest.class)))
                    .isInstanceOf(BadCredentialsException.class);
            verify(userRepository).save(argThat(u -> u.getFailedLoginAttempts() == 1 && u.getLockedUntil() == null));
        }
    }

    // ─────────────────────────────────────────────────────────
    @Nested
    @DisplayName("refresh()")
    class RefreshTests {

        @Test
        @DisplayName("issues new token pair on valid refresh token")
        void refresh_success() {
            RefreshTokenRequest req = new RefreshTokenRequest();
            req.setRefreshToken("valid.refresh.token");

            refreshTokenOf("valid.refresh.token");
            when(jwtTokenProvider.getAccessExpirySeconds()).thenReturn(900L);
            when(jwtTokenProvider.getRefreshExpirySeconds()).thenReturn(604800L);
            when(sessions.extend("s1", "r1")).thenReturn("r2");
            when(jwtTokenProvider.generateAccessToken(any(UserPrincipal.class), eq("s1"))).thenReturn("new.access.token");
            when(jwtTokenProvider.generateRefreshToken(any(UserPrincipal.class), eq("s1"), eq("r2"))).thenReturn("new.refresh.token");

            TokenResponse result = authService.refresh(req);

            assertThat(result.getAccessToken()).isEqualTo("new.access.token");
            assertThat(result.getRefreshToken()).isEqualTo("new.refresh.token");
        }

        @Test
        @DisplayName("throws TOKEN_EXPIRED on invalid refresh token")
        void refresh_throwsTokenExpired_whenInvalidToken() {
            RefreshTokenRequest req = new RefreshTokenRequest();
            req.setRefreshToken("bad.token");

            when(jwtTokenProvider.validateToken("bad.token")).thenReturn(false);

            assertThatThrownBy(() -> authService.refresh(req))
                    .isInstanceOf(AppException.class)
                    .hasMessageContaining("expired");
        }

        @Test
        @DisplayName("refuses a refresh token whose session ended")
        void refresh_refusedWhenSessionEnded() {
            RefreshTokenRequest req = new RefreshTokenRequest();
            req.setRefreshToken("reused.refresh.token");
            refreshTokenOf("reused.refresh.token");
            when(sessions.extend("s1", "r1")).thenReturn(null);

            assertThatThrownBy(() -> authService.refresh(req))
                    .isInstanceOf(AppException.class)
                    .hasMessageContaining("invalid");
        }

        private void refreshTokenOf(String token) {
            when(jwtTokenProvider.validateToken(token)).thenReturn(true);
            when(jwtTokenProvider.getTokenType(token)).thenReturn("refresh");
            when(jwtTokenProvider.getUsernameFromToken(token)).thenReturn("john.doe");
            when(jwtTokenProvider.getSessionKey(token)).thenReturn("s1");
            when(jwtTokenProvider.getRefreshKey(token)).thenReturn("r1");
            when(userRepository.findByUsernameAndIsDeletedFalse("john.doe")).thenReturn(Optional.of(activeUser));
        }
    }

    // ─────────────────────────────────────────────────────────
    @Nested
    @DisplayName("logout()")
    class LogoutTests {

        @Test
        @DisplayName("ends the session on logout")
        void logout_endsSession() {
            // Simulate authenticated context
            var auth = new UsernamePasswordAuthenticationToken(
                    userPrincipal, null, userPrincipal.getAuthorities());
            org.springframework.security.core.context.SecurityContextHolder
                    .getContext().setAuthentication(auth);

            authService.logout();

            verify(sessions).endCurrent("LOGOUT");
        }
    }

    @Test
    @DisplayName("login — with a picture due, the password is not looked at until it is solved")
    void login_pictureDue_passwordNotChecked() {
        when(ipWhitelistService.isAllowedPreAuth(any())).thenReturn(true);
        when(captcha.isNeededFor("john")).thenReturn(true);
        LoginRequest req = new LoginRequest();
        req.setUsernameOrEmail("john");
        req.setPassword("whatever");
        assertThatThrownBy(() -> authService.login(req, new org.springframework.mock.web.MockHttpServletRequest()))
                .isInstanceOf(AppException.class).hasMessageContaining("picture");
        org.mockito.Mockito.verifyNoInteractions(authenticationManager);
    }
}
