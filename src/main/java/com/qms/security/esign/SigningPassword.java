package com.qms.security.esign;

import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import com.qms.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Checks the password typed for a signature: the signer's own, or the tester's while testing as the signer. */
@Component
@RequiredArgsConstructor
public class SigningPassword {

    private final UserRepository  users;
    private final PasswordEncoder encoder;

    public boolean matches(String typed, User signer) {
        User owner = tester().flatMap(t -> users.findByIdAndIsDeletedFalse(t.id())).orElse(signer);
        return encoder.matches(typed, owner.getPasswordHash());
    }

    /** The support account working as the signed-in person, if any. */
    public static Optional<UserPrincipal.Tester> tester() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getPrincipal() instanceof UserPrincipal p
                ? Optional.ofNullable(p.getTestedBy()) : Optional.empty();
    }
}
