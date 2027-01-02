package com.qms.security.testas;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.qms.security.CustomUserDetailsService;
import com.qms.security.UserPrincipal;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * "Test as": on a test installation the support account works as another user without signing in again.
 *
 * The request names the person in {@link #HEADER}, and from there on it is that person's request: same rights,
 * same records, same rules. Only the signature password is the tester's own, and every entry in the audit trail
 * and every signature says who was testing. It is off unless the server setting APP_TEST_AS is true.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestAs {

    public static final String HEADER = "X-Test-As";
    static final String TESTER_ROLE = "SUPER_ADMIN";

    /** The person's own sign-in: their password, codes, keys and devices. */
    private static final Pattern OWN_ACCOUNT =
            Pattern.compile("^/api/v1/(users/\\d+/change-password|security/(totp|webauthn|devices)(/.*)?)$");

    @Value("${app.test-as:false}")
    private boolean on;

    private final CustomUserDetailsService users;
    private final ObjectMapper json;

    /** The person to go on as, or why not. */
    public record Result(UserPrincipal principal, String refusal) {
        static Result no(String why) { return new Result(null, why); }
    }

    @PostConstruct
    void warn() {
        if (on) log.warn("APP_TEST_AS is on: the support account can work and sign as any user. This must not be an installation with real records.");
    }

    /** May the signed-in person use this, also while already testing as somebody? */
    public boolean mayUse() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return on && auth != null && auth.getPrincipal() instanceof UserPrincipal p
                && (p.getTestedBy() != null || isTester(p));
    }

    public Result person(String username, UserPrincipal caller, HttpServletRequest request) {
        if (!on) return Result.no("Testing as another user is switched off on this server.");
        if (!isTester(caller)) return Result.no("Only the BaserasTech support account can test as another user.");
        if (!"GET".equals(request.getMethod()) && OWN_ACCOUNT.matcher(request.getRequestURI()).matches()) {
            return Result.no("The password and sign-in of a person can't be changed while testing as them.");
        }
        UserPrincipal person;
        try {
            person = (UserPrincipal) users.loadUserByUsername(username.trim());
        } catch (UsernameNotFoundException e) {
            return Result.no("There is no user " + username + ".");
        }
        if (!person.isEnabled()) return Result.no(person.getFullName() + " is switched off.");
        if (isTester(person)) return Result.no("This is the support account itself.");
        return new Result(person.testedBy(caller), null);
    }

    public void refuse(HttpServletResponse response, String why) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        json.writeValue(response.getWriter(), Map.of("success", false, "code", "TEST_AS_REFUSED", "message", why));
    }

    private static boolean isTester(UserPrincipal p) { return p.getRoleNames().contains(TESTER_ROLE); }
}
