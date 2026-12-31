package com.qms.module.notification.service;

import com.qms.common.product.Product;
import com.qms.common.product.Products;
import com.qms.common.enums.QmsRecordType;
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
import java.util.ArrayList;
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

    /** The record type of a message about a document; every other type is a quality record. */
    public static final String DOCUMENT = "DOCUMENT";

    /** What the messages may be about: only the products that are on. */
    private List<String> kinds() {
        List<String> kinds = new ArrayList<>(List.of(QmsRecordType.AUDIT_SCHEDULE.name()));   // audits belong to every installation
        if (products.isOn(Product.QMS)) for (QmsRecordType t : QmsRecordType.values()) kinds.add(t.name());
        if (products.isOn(Product.DMS)) kinds.add(DOCUMENT);
        return kinds;
    }

    @Transactional(readOnly = true)
    public long myUnreadCount() {
        return repo.countByRecipientUserIdAndRecordTypeInAndReadAtIsNullAndIsDeletedFalse(me(), kinds());
    }

    @Transactional(readOnly = true)
    public List<InAppNotification> myUnread() {
        return repo.findTop50ByRecipientUserIdAndRecordTypeInAndReadAtIsNullAndIsDeletedFalseOrderByCreatedAtDesc(me(), kinds());
    }

    @Transactional(readOnly = true)
    public Page<InAppNotification> myAll(Pageable pageable) {
        return repo.findAllByRecipientUserIdAndRecordTypeInAndIsDeletedFalseOrderByCreatedAtDesc(me(), kinds(), pageable);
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
        return repo.markAllRead(me(), kinds(), LocalDateTime.now());
    }

    private Long me() {
        return orgSecurity.currentUser().map(User::getId)
                .orElseThrow(() -> AppException.forbidden("Not authenticated."));
    }
}
