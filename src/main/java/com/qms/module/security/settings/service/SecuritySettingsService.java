package com.qms.module.security.settings.service;

import com.qms.common.exception.AppException;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.security.settings.entity.SecuritySetting;
import com.qms.module.security.settings.repository.SecuritySettingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Phase 4 Stage 3D — Admin-tunable security settings.
 *
 * Reads are small and frequent (login path), so the service caches
 * typed values on top of the repo. The defaults exist as class
 * constants so a fresh DB is usable before an admin touches
 * anything.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SecuritySettingsService {

    public static final String K_LOCKOUT_THRESHOLD      = "failed_login_lockout_threshold";
    public static final String K_LOCKOUT_MINUTES        = "failed_login_lockout_minutes";
    public static final String K_CAPTCHA_AFTER_ATTEMPTS = "captcha_after_failed_attempts";
    public static final String K_PASSWORD_EXPIRY_DAYS   = "password_expiry_days";
    public static final String K_PASSWORD_WARN_DAYS     = "password_expiry_warn_days";
    public static final String K_MIN_USERNAME_LENGTH    = "min_username_length";
    public static final String K_SESSION_IDLE_MINUTES   = "session_idle_minutes";

    private static final Map<String, String> DEFAULTS = Map.of(
            K_LOCKOUT_THRESHOLD,      "5",
            K_LOCKOUT_MINUTES,        "15",
            K_CAPTCHA_AFTER_ATTEMPTS, "3",
            K_PASSWORD_EXPIRY_DAYS,   "90",
            K_PASSWORD_WARN_DAYS,     "7",
            K_MIN_USERNAME_LENGTH,    "4",
            K_SESSION_IDLE_MINUTES,   "30"
    );

    private final SecuritySettingRepository repo;
    private final OrgSecurityService        security;

    @Transactional(readOnly = true)
    public List<SecuritySetting> listAll() {
        return repo.findAllByIsDeletedFalseOrderBySettingKeyAsc();
    }

    @Transactional(readOnly = true)
    public String getString(String key) {
        return repo.findBySettingKeyAndIsDeletedFalse(key)
                .map(SecuritySetting::getSettingValue)
                .orElse(DEFAULTS.get(key));
    }

    @Transactional(readOnly = true)
    public int getInt(String key) {
        try { return Integer.parseInt(getString(key)); }
        catch (NumberFormatException e) {
            log.warn("security setting {} not an integer — using default", key);
            return Integer.parseInt(DEFAULTS.get(key));
        }
    }

    @Transactional
    public SecuritySetting save(SecuritySetting req) {
        if (req.getSettingKey() == null || req.getSettingValue() == null) {
            throw AppException.badRequest("settingKey and settingValue are required.");
        }
        if (!DEFAULTS.containsKey(req.getSettingKey())) {
            throw AppException.badRequest("Unknown security setting key: " + req.getSettingKey());
        }
        // Range guards on well-known keys so a bad save can't brick login
        int v;
        try { v = Integer.parseInt(req.getSettingValue().trim()); }
        catch (NumberFormatException e) { throw AppException.badRequest(req.getSettingKey() + " must be an integer."); }
        switch (req.getSettingKey()) {
            case K_LOCKOUT_THRESHOLD      -> require(v >= 2  && v <= 100,  "threshold must be 2..100");
            case K_LOCKOUT_MINUTES        -> require(v >= 1  && v <= 1440, "minutes must be 1..1440");
            case K_CAPTCHA_AFTER_ATTEMPTS -> require(v >= 1  && v <= 100,  "attempts must be 1..100");
            case K_PASSWORD_EXPIRY_DAYS   -> require(v >= 7  && v <= 3650, "days must be 7..3650");
            case K_PASSWORD_WARN_DAYS     -> require(v >= 0  && v <= 365,  "warn days must be 0..365");
            case K_MIN_USERNAME_LENGTH    -> require(v >= 3  && v <= 50,   "min username length must be 3..50");
            case K_SESSION_IDLE_MINUTES   -> require(v >= 1  && v <= 1440, "minutes must be 1..1440");
        }

        SecuritySetting row = repo.findBySettingKeyAndIsDeletedFalse(req.getSettingKey())
                .orElseGet(SecuritySetting::new);
        row.setSettingKey(req.getSettingKey());
        row.setSettingValue(req.getSettingValue().trim());
        row.setLabel(req.getLabel());
        row.setDescription(req.getDescription());
        security.currentUser().ifPresent(u -> row.setUpdatedById(u.getId()));
        return repo.save(row);
    }

    private void require(boolean cond, String msg) {
        if (!cond) throw AppException.badRequest(msg);
    }
}
