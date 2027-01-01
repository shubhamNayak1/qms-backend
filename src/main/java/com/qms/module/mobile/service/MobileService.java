package com.qms.module.mobile.service;

import com.qms.common.product.Product;
import com.qms.common.product.Products;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.mobile.dto.MobileInboxItem;
import com.qms.module.mobile.entity.MobileDevice;
import com.qms.module.mobile.repository.MobileDeviceRepository;
import com.qms.module.org.service.OrgSecurityService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Phase 3 Block #13 — mobile companion backend.
 *
 * - Device-token registry: register / refresh / drop.
 * - Inbox: union of the current user's assigned-but-open QMS records
 *   across every module, flattened to a compact DTO suitable for
 *   mobile list rendering. A single UNION ALL native query keeps it
 *   cheap — no fan-out through every module's service.
 *
 * Approve / reject hits the per-module workflow service through its
 * normal endpoint; this layer isn't a second workflow engine, just a
 * mobile-shaped view.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MobileService {

    @PersistenceContext
    private final EntityManager em;

    private final MobileDeviceRepository deviceRepo;
    private final OrgSecurityService     orgSecurity;
    private final Products               products;

    // ── Device registry ──

    @Transactional
    public MobileDevice register(String deviceId, MobileDevice.Platform platform, String pushToken,
                                 String appVersion, String osVersion, String locale) {
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        MobileDevice row = deviceRepo.findByUserIdAndDeviceIdAndIsDeletedFalse(me.getId(), deviceId)
                .orElseGet(MobileDevice::new);
        row.setUserId(me.getId());
        row.setDeviceId(deviceId);
        row.setPlatform(platform);
        row.setPushToken(pushToken);
        row.setAppVersion(appVersion);
        row.setOsVersion(osVersion);
        row.setLocale(locale);
        row.setLastSeenAt(ZoneIds.nowApp());
        return deviceRepo.save(row);
    }

    @Transactional
    public void drop(String deviceId) {
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        deviceRepo.findByUserIdAndDeviceIdAndIsDeletedFalse(me.getId(), deviceId).ifPresent(row -> {
            row.setIsDeleted(true);
            deviceRepo.save(row);
        });
    }

    @Transactional(readOnly = true)
    public List<MobileDevice> myDevices() {
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        return deviceRepo.findAllByUserIdAndIsDeletedFalse(me.getId());
    }

    // ── Inbox ──

    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public List<MobileInboxItem> inbox() {
        if (!products.isOn(Product.QMS)) return List.of();   // lists quality records only
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));

        String sql = """
            SELECT 'CAPA' AS kind, id, record_number, title, status, priority, created_at
              FROM qms_capa
             WHERE is_deleted = FALSE AND assigned_to_id = :uid
               AND status NOT IN ('CLOSED','REJECTED','EFFECTIVENESS_VERIFIED','EFFECTIVENESS_FAILED')
            UNION ALL
            SELECT 'DEVIATION', id, record_number, title, status, priority, created_at
              FROM qms_deviation
             WHERE is_deleted = FALSE AND assigned_to_id = :uid
               AND status NOT IN ('CLOSED','REJECTED')
            UNION ALL
            SELECT 'INCIDENT', id, record_number, title, status, priority, created_at
              FROM qms_incident
             WHERE is_deleted = FALSE AND assigned_to_id = :uid
               AND status NOT IN ('CLOSED','REJECTED')
            UNION ALL
            SELECT 'CHANGE_CONTROL', id, record_number, title, status, priority, created_at
              FROM qms_change_control
             WHERE is_deleted = FALSE AND assigned_to_id = :uid
               AND status NOT IN ('CLOSED','REJECTED')
            UNION ALL
            SELECT 'MARKET_COMPLAINT', id, record_number, title, status, priority, created_at
              FROM qms_market_complaint
             WHERE is_deleted = FALSE AND assigned_to_id = :uid
               AND status NOT IN ('CLOSED','REJECTED')
            UNION ALL
            SELECT 'OOS', id, record_number, product_name, status, NULL, created_at
              FROM qms_oos
             WHERE is_deleted = FALSE AND analyst_id = :uid
               AND status NOT IN ('CLOSED','REJECTED')
            ORDER BY 7 DESC
            LIMIT 200
            """;

        List<Object[]> rows = em.createNativeQuery(sql)
                .setParameter("uid", me.getId())
                .getResultList();

        LocalDateTime now = ZoneIds.nowApp();
        List<MobileInboxItem> out = new ArrayList<>();
        for (Object[] r : rows) {
            LocalDateTime raisedAt = r[6] == null ? null : ((Timestamp) r[6]).toLocalDateTime();
            long days = raisedAt == null ? 0 : ChronoUnit.DAYS.between(raisedAt, now);
            out.add(MobileInboxItem.builder()
                    .recordType(String.valueOf(r[0]))
                    .id(((Number) r[1]).longValue())
                    .recordNumber(String.valueOf(r[2]))
                    .title(r[3] == null ? "" : String.valueOf(r[3]))
                    .status(String.valueOf(r[4]))
                    .priority(r[5] == null ? null : String.valueOf(r[5]))
                    .raisedAt(raisedAt)
                    .daysOpen(days)
                    .build());
        }
        return out;
    }
}
