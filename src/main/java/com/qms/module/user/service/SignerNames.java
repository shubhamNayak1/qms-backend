package com.qms.module.user.service;

import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Turns a stored user name into the person's full name, as signed papers must show it. */
@Component
@RequiredArgsConstructor
public class SignerNames {

    private static final long KEEP_MS = 60_000;   // a changed name shows after a minute

    private final UserRepository users;
    private final Map<String, Known> known = new ConcurrentHashMap<>();

    private record Known(String fullName, long at) {}

    /** The full name, or the stored text when it is not a user name (an older record may hold the full name already). */
    public String fullName(String username) {
        if (username == null || username.isBlank()) return username;
        Known k = known.get(username);
        if (k == null || System.currentTimeMillis() - k.at() > KEEP_MS) {
            String full = users.findFirstByUsernameOrderByIdDesc(username).map(User::getFullName).filter(n -> !n.isBlank()).orElse(username);
            known.put(username, k = new Known(full, System.currentTimeMillis()));
        }
        return k.fullName();
    }

    /** "Ananya Verma (a.verma)" */
    public String printed(String username) {
        String full = fullName(username);
        return full == null || full.equals(username) ? username : full + " (" + username + ")";
    }
}
