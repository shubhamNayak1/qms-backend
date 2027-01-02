package com.qms.security.testas;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import com.qms.security.CustomUserDetailsService;
import com.qms.security.SecurityUtils;
import com.qms.security.UserPrincipal;
import com.qms.security.esign.SigningPassword;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TestAsTest {

    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final CustomUserDetailsService details = mock(CustomUserDetailsService.class);
    private final UserRepository users = mock(UserRepository.class);
    private final TestAs testAs = new TestAs(details, new ObjectMapper());

    private final User support = user(1L, "support", "SUPER_ADMIN", true);
    private final User karthik = user(2L, "karthik", "HOD", true);

    @BeforeEach void on() {
        ReflectionTestUtils.setField(testAs, "on", true);
        when(details.loadUserByUsername("karthik")).thenReturn(UserPrincipal.create(karthik));
    }

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    @Test void theSupportAccountGoesOnAsThePerson() {
        var r = ask("karthik", support);
        assertThat(r.refusal()).isNull();
        assertThat(r.principal().getId()).isEqualTo(2L);
        assertThat(r.principal().getRoleNames()).containsExactly("HOD");
        assertThat(r.principal().getTestedBy().id()).isEqualTo(1L);
    }

    @Test void nobodyCanWhenItIsSwitchedOff() {
        ReflectionTestUtils.setField(testAs, "on", false);
        assertThat(ask("karthik", support).refusal()).contains("switched off on this server");
    }

    @Test void nobodyElseCan() { assertThat(ask("karthik", user(3L, "admin", "ADMIN", true)).refusal()).contains("Only"); }

    @Test void notAsASwitchedOffPersonNorAsTheSupportAccount() {
        when(details.loadUserByUsername("gone")).thenReturn(UserPrincipal.create(user(4L, "gone", "HOD", false)));
        when(details.loadUserByUsername("support")).thenReturn(UserPrincipal.create(support));
        assertThat(ask("gone", support).refusal()).contains("is switched off");
        assertThat(ask("support", support).refusal()).contains("support account itself");
    }

    @Test void thePasswordOfThePersonStaysTheirOwn() {
        var r = testAs.person("karthik", UserPrincipal.create(support), new MockHttpServletRequest("PATCH", "/api/v1/users/2/change-password"));
        assertThat(r.refusal()).contains("can't be changed");
    }

    @Test void theTesterSignsWithTheOwnPasswordAndIsNamed() {
        when(users.findByIdAndIsDeletedFalse(1L)).thenReturn(Optional.of(support));
        var signing = new SigningPassword(users, encoder);
        signIn(ask("karthik", support).principal());
        assertThat(signing.matches("support-pw", karthik)).isTrue();
        assertThat(signing.matches("karthik-pw", karthik)).isFalse();
        assertThat(SecurityUtils.getCurrentPrincipal().orElseThrow().getFullName()).endsWith("(tested by support)");
    }

    @Test void inNormalWorkOnlyTheOwnPasswordSigns() {
        var signing = new SigningPassword(users, encoder);
        signIn(UserPrincipal.create(karthik));
        assertThat(signing.matches("karthik-pw", karthik)).isTrue();
        assertThat(signing.matches("support-pw", karthik)).isFalse();
        assertThat(SecurityUtils.getCurrentPrincipal().orElseThrow().getFullName()).doesNotContain("tested by");
    }

    private TestAs.Result ask(String person, User caller) {
        return testAs.person(person, UserPrincipal.create(caller), new MockHttpServletRequest("GET", "/api/v1/auth/me"));
    }

    private static void signIn(UserPrincipal p) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(p, null, p.getAuthorities()));
    }

    private User user(Long id, String name, String role, boolean active) {
        User u = User.builder().username(name).firstName(name).lastName("X").isActive(active).passwordHash(encoder.encode(name + "-pw"))
                .roles(Set.of(Role.builder().name(role).permissions(Set.of()).build())).build();
        u.setId(id);
        return u;
    }
}
