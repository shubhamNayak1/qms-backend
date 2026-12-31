package com.qms.module.security.captcha;

import com.qms.module.security.settings.service.SecuritySettingsService;
import com.qms.module.user.service.LoginAttemptService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CaptchaServiceTest {

    private final SecuritySettingsService settings = mock(SecuritySettingsService.class);
    private final LoginAttemptService attempts = mock(LoginAttemptService.class);
    private final CaptchaService captcha = new CaptchaService(settings, attempts);

    private void after(int failures) {
        when(settings.getInt(SecuritySettingsService.K_CAPTCHA_AFTER_ATTEMPTS)).thenReturn(3);
        when(attempts.failuresOf("asha")).thenReturn(failures);
    }

    private String answerOf(String id) {
        Object open = ((Map<?, ?>) ReflectionTestUtils.getField(captcha, "open")).get(id);
        return (String) ReflectionTestUtils.invokeMethod(open, "answer");
    }

    @Test void notAskedBeforeTheNumberInTheSettings() {
        after(2);
        assertThat(captcha.challengeFor("asha").required()).isFalse();
    }

    @Test void askedFromThatNumberOn_andGoodForOneTry() {
        after(3);
        var c = captcha.challengeFor("asha");
        assertThat(c.required()).isTrue();
        assertThat(c.image()).startsWith("data:image/png;base64,");
        String answer = answerOf(c.id());
        assertThat(captcha.solves(c.id(), " " + answer.toLowerCase() + " ")).isTrue();
        assertThat(captcha.solves(c.id(), answer)).isFalse();
    }

    @Test void aWrongAnswerUsesThePictureUp() {
        after(3);
        var c = captcha.challengeFor("asha");
        String answer = answerOf(c.id());
        assertThat(captcha.solves(c.id(), "?????")).isFalse();
        assertThat(captcha.solves(c.id(), answer)).isFalse();
        assertThat(captcha.solves(null, answer)).isFalse();
    }

    @Test void everyCharacterCanBeDrawn() {
        assertThat(CaptchaPicture.png(CaptchaPicture.LETTERS, new Random(1))).isNotEmpty();
    }
}
