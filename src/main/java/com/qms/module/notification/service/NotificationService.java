package com.qms.module.notification.service;

import com.qms.common.exception.AppException;
import com.qms.common.product.Products;
import com.qms.module.notification.dto.NotificationCategory;
import com.qms.module.notification.dto.NotificationItem;
import com.qms.module.notification.dto.NotificationSeverity;
import com.qms.module.notification.dto.NotificationSummary;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.Role;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import com.qms.module.user.service.PasswordPolicyService;
import com.qms.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class NotificationService {

    // ── Repositories ──────────────────────────────────────────

    private final UserRepository                  userRepository;
    private final PasswordPolicyService           passwordPolicyService;
    private final OrgSecurityService              orgSecurityService;

    private final Products         products;
    private final List<BellSource> sources;   // one per product, in display order

    // ── Thresholds ────────────────────────────────────────────

    private static final int PWD_EXPIRY_WARN_DAYS    = 7;   // password expiry warning

    // ─────────────────────────────────────────────────────────
    // Public API
    // ─────────────────────────────────────────────────────────

    public NotificationSummary getNotificationsForCurrentUser() {
        Long userId = SecurityUtils.getCurrentUserId()
                .orElseThrow(() -> AppException.unauthorized("Not authenticated"));

        User user = userRepository.findByIdAndIsDeletedFalse(userId)
                .orElseThrow(() -> AppException.notFound("User", userId));

        Set<String> roles = user.getRoles().stream()
                .map(Role::getName)
                .collect(Collectors.toSet());

        LocalDate today = LocalDate.now();
        BellSource.Reader reader = new BellSource.Reader(user, roles, orgSecurityService.isUserQaHead(user), orgSecurityService.isUserSiteHead(user),
                orgSecurityService.isUserQaReviewer(user), orgSecurityService.isUserRa(user), today);

        List<NotificationItem> all = new ArrayList<>(buildSystemNotifications(user, today));
        products.activeParts(sources).forEach(p -> all.addAll(p.items(reader)));

        // Sort: CRITICAL → WARNING → INFO, then earliest dueDate first (null last)
        all.sort(Comparator
                .comparingInt((NotificationItem n) -> n.getSeverity().ordinal())
                .thenComparing(n -> n.getDueDate() != null ? n.getDueDate() : LocalDate.MAX));

        // Aggregate counts
        Map<String, Integer> countByCategory = all.stream()
                .collect(Collectors.groupingBy(
                        n -> n.getCategory().name(),
                        Collectors.summingInt(n -> 1)));

        long critical = all.stream().filter(n -> n.getSeverity() == NotificationSeverity.CRITICAL).count();
        long warning  = all.stream().filter(n -> n.getSeverity() == NotificationSeverity.WARNING).count();
        long info     = all.stream().filter(n -> n.getSeverity() == NotificationSeverity.INFO).count();

        return NotificationSummary.builder()
                .totalCount(all.size())
                .criticalCount((int) critical)
                .warningCount((int) warning)
                .infoCount((int) info)
                .countByCategory(countByCategory)
                .notifications(all)
                .build();
    }

    // ─────────────────────────────────────────────────────────
    // SYSTEM notifications
    // ─────────────────────────────────────────────────────────

    private List<NotificationItem> buildSystemNotifications(User user, LocalDate today) {
        List<NotificationItem> items = new ArrayList<>();

        // 1 — Must change password (forced by admin or first login)
        if (Boolean.TRUE.equals(user.getMustChangePassword())) {
            items.add(NotificationItem.builder()
                    .title("Password Change Required")
                    .message("Your password must be changed before you can continue using the system.")
                    .severity(NotificationSeverity.CRITICAL)
                    .category(NotificationCategory.SYSTEM)
                    .module("PASSWORD")
                    .actionRequired("Change your password immediately")
                    .link("/profile/change-password")
                    .createdAt(LocalDateTime.now())
                    .build());
        }

        // 2 — Password expiring soon (based on active policy)
        int validPeriod = passwordPolicyService.getActiveValidPeriod();
        if (validPeriod > 0 && user.getPasswordChangedAt() != null) {
            LocalDate expiryDate = user.getPasswordChangedAt().toLocalDate().plusDays(validPeriod);
            long daysLeft = today.until(expiryDate, ChronoUnit.DAYS);

            if (daysLeft >= 0 && daysLeft <= PWD_EXPIRY_WARN_DAYS) {
                items.add(NotificationItem.builder()
                        .title("Password Expiring Soon")
                        .message("Your password will expire in " + daysLeft + " day(s) on " + expiryDate + ". "
                                + "Please change it before it expires to avoid being locked out.")
                        .severity(NotificationSeverity.WARNING)
                        .category(NotificationCategory.SYSTEM)
                        .module("PASSWORD")
                        .dueDate(expiryDate)
                        .overdue(false)
                        .actionRequired("Change your password before " + expiryDate)
                        .link("/profile/change-password")
                        .createdAt(LocalDateTime.now())
                        .build());
            }
        }

        return items;
    }
}
