package com.qms.module.notification.service;

import com.qms.common.product.Product;
import com.qms.common.product.Products;
import com.qms.common.exception.AppException;
import com.qms.module.notification.entity.InAppNotification;
import com.qms.module.notification.entity.InAppNotification.Severity;
import com.qms.module.notification.repository.InAppNotificationRepository;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Phase 4 Stage 6C — In-app notifications.
 *
 * Writes by {@link QmsRecordNotifier} on every workflow event, read by the
 * frontend as:
 *   GET /unread-count   — bell-badge integer
 *   GET /unread         — top 50 for the dropdown
 *   GET /all            — paged scrollback
 *   POST /{id}/read     — mark one read
 *   POST /read-all      — mark all mine read (used on dismiss-all)
 *
 * The bean is never allowed to throw from {@link #enqueue(...)} — a
 * failure to persist a pop-up must not roll back the workflow move that
 * triggered it. Callers wrap their own transaction; this bean uses
 * Propagation.REQUIRES_NEW so a write failure stays local.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InAppNotificationService {

    private final InAppNotificationRepository repo;
    private final OrgSecurityService          orgSecurity;
    private final Products                    products;

    // ── Writes ──

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public InAppNotification enqueue(Long recipientUserId, String eventCode, Severity severity,
                                     String recordType, Long recordId, String recordNumber,
                                     String title, String body, String url) {
        if (recipientUserId == null || title == null || title.isBlank()) return null;
        try {
            return repo.save(InAppNotification.builder()
                    .recipientUserId(recipientUserId)
                    .eventCode(eventCode == null ? "GENERIC" : eventCode)
                    .severity(severity == null ? Severity.INFO : severity)
                    .recordType(recordType)
                    .recordId(recordId)
                    .recordNumber(recordNumber)
                    .title(title.length() > 255 ? title.substring(0, 255) : title)
                    .body(body)
                    .url(url)
                    .build());
        } catch (Exception ex) {
            log.warn("in-app enqueue failed for user={} event={}: {}",
                    recipientUserId, eventCode, ex.getMessage());
            return null;
        }
    }

    // ── Reads ──

    /** Only quality records write these messages (see QmsRecordNotifier), so without QMS there are none to show. */
    private boolean here() { return products.isOn(Product.QMS); }

    @Transactional(readOnly = true)
    public long myUnreadCount() {
        if (!here()) return 0;
        Long me = me();
        return repo.countByRecipientUserIdAndReadAtIsNullAndIsDeletedFalse(me);
    }

    @Transactional(readOnly = true)
    public List<InAppNotification> myUnread() {
        if (!here()) return List.of();
        return repo.findTop50ByRecipientUserIdAndReadAtIsNullAndIsDeletedFalseOrderByCreatedAtDesc(me());
    }

    @Transactional(readOnly = true)
    public Page<InAppNotification> myAll(Pageable pageable) {
        if (!here()) return Page.empty(pageable);
        return repo.findAllByRecipientUserIdAndIsDeletedFalseOrderByCreatedAtDesc(me(), pageable);
    }

    // ── Mutations ──

    @Transactional
    public InAppNotification markRead(Long id) {
        InAppNotification row = repo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("InAppNotification", id));
        Long meId = me();
        if (!row.getRecipientUserId().equals(meId) && !orgSecurity.isSuperAdmin()) {
            throw AppException.forbidden("Not your notification.");
        }
        if (row.getReadAt() == null) {
            row.setReadAt(LocalDateTime.now());
            repo.save(row);
        }
        return row;
    }

    @Transactional
    public int markAllMineRead() {
        List<InAppNotification> unread = repo
                .findTop50ByRecipientUserIdAndReadAtIsNullAndIsDeletedFalseOrderByCreatedAtDesc(me());
        LocalDateTime now = LocalDateTime.now();
        for (InAppNotification r : unread) r.setReadAt(now);
        repo.saveAll(unread);
        return unread.size();
    }

    private Long me() {
        return orgSecurity.currentUser().map(User::getId)
                .orElseThrow(() -> AppException.forbidden("Not authenticated."));
    }
}
