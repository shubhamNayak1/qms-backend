package com.qms.module.security.captcha;

import com.qms.module.security.settings.service.SecuritySettingsService;
import com.qms.module.user.service.LoginAttemptService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The picture question on the sign-in page. It is asked once an account name has
 * had as many wrong sign-ins in a row as Admin, Security says, so that a program
 * can't go on trying passwords. Each picture is good for one try within five
 * minutes. Made and kept here: no outside service, and a single server instance.
 */
@Service
@RequiredArgsConstructor
public class CaptchaService {

    private static final int LENGTH = 5;
    private static final int TTL_SECONDS = 300;
    private static final int MAX_OPEN = 5_000;

    /** What the sign-in page needs: whether to ask, and the picture. */
    public record Challenge(boolean required, String id, String image) {}

    private record Open(String answer, Instant until) {}

    private final SecuritySettingsService settings;
    private final LoginAttemptService attempts;

    private final Map<String, Open> open = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    public boolean isNeededFor(String usernameOrEmail) {
        return attempts.failuresOf(usernameOrEmail) >= settings.getInt(SecuritySettingsService.K_CAPTCHA_AFTER_ATTEMPTS);
    }

    public Challenge challengeFor(String usernameOrEmail) {
        if (!isNeededFor(usernameOrEmail)) return new Challenge(false, null, null);
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < LENGTH; i++) text.append(CaptchaPicture.LETTERS.charAt(random.nextInt(CaptchaPicture.LETTERS.length())));
        String id = UUID.randomUUID().toString();
        makeRoom();
        open.put(id, new Open(text.toString(), Instant.now().plusSeconds(TTL_SECONDS)));
        return new Challenge(true, id, "data:image/png;base64,"
                + Base64.getEncoder().encodeToString(CaptchaPicture.png(text.toString(), random)));
    }

    /** Right answer to a live picture. The picture is used up either way. */
    public boolean solves(String id, String answer) {
        Open asked = id == null ? null : open.remove(id);
        return asked != null && answer != null && Instant.now().isBefore(asked.until())
                && asked.answer().equalsIgnoreCase(answer.replaceAll("\\s", ""));
    }

    private void makeRoom() {
        if (open.size() < MAX_OPEN) return;
        open.values().removeIf(o -> Instant.now().isAfter(o.until()));
        if (open.size() >= MAX_OPEN) open.clear();   // a flood: people get a new picture
    }
}
