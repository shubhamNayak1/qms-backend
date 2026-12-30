package com.qms.module.notification;

import com.qms.module.notification.entity.EmailDeliveryLog;
import com.qms.module.notification.entity.EmailDeliveryLog.Outcome;
import com.qms.module.notification.entity.UserDigestPref;
import com.qms.module.notification.repository.EmailDeliveryLogRepository;
import com.qms.module.notification.repository.UserNotifyPrefRepository;
import com.qms.module.notification.sender.EmailSender;
import com.qms.module.notification.sender.NoEmailSender;
import com.qms.module.notification.service.EmailDigestService;
import com.qms.module.notification.service.EmailNotificationService;
import com.qms.module.notification.service.EmailTemplateService;
import com.qms.module.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EmailSkippedTest {

    private final EmailTemplateService templates = mock(EmailTemplateService.class);
    private final EmailDeliveryLogRepository rows = mock(EmailDeliveryLogRepository.class);
    private final EmailDigestService digest = mock(EmailDigestService.class);
    private final User user = User.builder().username("reader").email("reader@example.test").build();

    @BeforeEach
    void setUp() { when(rows.save(any())).thenAnswer(i -> i.getArgument(0)); }

    private EmailDeliveryLog notify(EmailSender sender) {
        return new EmailNotificationService(templates, rows, mock(UserNotifyPrefRepository.class), sender, digest).notifyUser("ANY", user, Map.of());
    }

    @Test
    void skipsWithoutMailServer() {
        EmailDeliveryLog row = notify(new NoEmailSender());
        assertThat(row.getOutcome()).isEqualTo(Outcome.SKIPPED_NO_SERVER);
        assertThat(row.getTransport()).isEqualTo("NOOP");
        verifyNoInteractions(templates, digest);
    }

    @Test
    void sendsWithMailServer() {
        when(templates.render(any(), any())).thenReturn(new EmailTemplateService.Rendered("Subject", "<p>x</p>", "x"));
        when(digest.frequencyFor(any())).thenReturn(UserDigestPref.Frequency.IMMEDIATE);
        EmailSender smtp = mock(EmailSender.class);
        when(smtp.available()).thenReturn(true);
        when(smtp.transport()).thenReturn("SMTP");
        assertThat(notify(smtp).getOutcome()).isEqualTo(Outcome.SENT);
        verify(smtp).send("reader@example.test", "Subject", "<p>x</p>", "x");
    }
}
