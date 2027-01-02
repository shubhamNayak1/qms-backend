package com.qms.module.qms.qrm.service;

import com.qms.common.util.CodeWords;
import com.qms.module.notification.service.EmailNotificationService;
import com.qms.module.qms.common.notify.QmsNextPeople;
import com.qms.module.qms.qrm.repository.RiskRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Map;

/** A mail to everyone who decides on risks, as soon as one is scored high or critical. */
@Slf4j
@Component
@RequiredArgsConstructor
public class RiskAlerts {

    private final RiskRepository           risks;
    private final QmsNextPeople            people;
    private final EmailNotificationService emails;

    @Value("${qms.email.base-url:https://qms.baserastech.com}")
    private String baseUrl;

    @Async
    @TransactionalEventListener(fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(RiskService.Serious e) {
        try {
            var r = risks.findByIdAndIsDeletedFalse(e.riskId()).orElse(null);
            if (r == null) return;
            String level = CodeWords.of(r.getRiskLevel());
            people.crew().holding("RISK_REVIEW").forEach(u -> emails.notifyUser("QUALITY_DUE", u, Map.of(
                    "headline", level + " risk " + r.getRiskNumber(), "message", "A risk was scored " + level.toLowerCase() + ". It needs measures and a second person who decides.",
                    "details", r.getRiskNumber() + " " + r.getTitle() + "\nRPN " + r.getRpn(), "deepLink", baseUrl + "/qms/registers/risk")));
        } catch (RuntimeException ex) {
            log.warn("Mail about risk {} failed: {}", e.riskId(), ex.getMessage());
        }
    }
}
