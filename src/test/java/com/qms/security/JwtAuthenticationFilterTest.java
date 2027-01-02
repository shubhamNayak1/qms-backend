package com.qms.security;

import com.qms.module.user.service.UserSessionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JwtAuthenticationFilterTest {

    private final JwtTokenProvider tokens = mock(JwtTokenProvider.class);
    private final CustomUserDetailsService users = mock(CustomUserDetailsService.class);

    private final UserSessionService sessions = mock(UserSessionService.class);

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test void aSwitchedOffUserIsNoLongerSignedIn() throws Exception { assertThat(signedIn(true)).isFalse(); }

    @Test void aTokenOfAnEndedSessionIsRefused() throws Exception {
        when(sessions.use("s1")).thenReturn(false);
        assertThat(signIn(false)).isFalse();
    }

    @Test void anActiveUserStaysSignedIn() throws Exception { assertThat(signedIn(false)).isTrue(); }

    private boolean signedIn(boolean disabled) throws Exception {
        when(sessions.use("s1")).thenReturn(true);
        return signIn(disabled);
    }

    private boolean signIn(boolean disabled) throws Exception {
        when(tokens.getSessionKey("t")).thenReturn("s1");
        when(tokens.validateToken("t")).thenReturn(true);
        when(tokens.getTokenType("t")).thenReturn("access");
        when(tokens.getUsernameFromToken("t")).thenReturn("ann");
        when(users.loadUserByUsername("ann")).thenReturn(User.withUsername("ann").password("x").disabled(disabled).authorities("A").build());
        var req = new MockHttpServletRequest();
        req.addHeader("Authorization", "Bearer t");
        new JwtAuthenticationFilter(tokens, users, sessions, new com.qms.security.testas.TestAs(users, new com.fasterxml.jackson.databind.ObjectMapper())).doFilter(req, new MockHttpServletResponse(), new MockFilterChain());
        return SecurityContextHolder.getContext().getAuthentication() != null;
    }
}
