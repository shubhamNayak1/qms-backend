package com.qms.module.security.ipwhitelist.service;

import com.qms.common.exception.AppException;
import com.qms.module.security.ipwhitelist.entity.IpWhitelistRule;
import com.qms.module.security.ipwhitelist.entity.IpWhitelistRule.Scope;
import com.qms.module.security.ipwhitelist.repository.IpWhitelistRuleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Set;

/**
 * Phase 4 Stage 3B — IP whitelist evaluation.
 *
 * Rule semantics:
 *   ALLOW-list by default. If ANY enabled ALLOW rule exists for the
 *   relevant scope, the request IP must match at least one of them.
 *   A scope with no rules at all is permissive.
 *
 *   Scope order checked on login:
 *     GLOBAL — if any enabled, caller's IP must match one.
 *     ROLE   — for each of the user's roles that has rules,
 *              caller's IP must match at least one of that role's.
 *     USER   — if any enabled rows for this user, IP must match
 *              at least one of them.
 *
 *   All three scopes are AND-ed: a request must satisfy every
 *   scope that has at least one configured rule.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IpWhitelistService {

    private final IpWhitelistRuleRepository repo;

    // ── Admin CRUD ──

    @Transactional(readOnly = true)
    public List<IpWhitelistRule> listAll() {
        return repo.findAllByIsDeletedFalseOrderByScopeAscCidrAsc();
    }

    @Transactional
    public IpWhitelistRule save(IpWhitelistRule req) {
        if (req.getScope() == null || req.getCidr() == null) {
            throw AppException.badRequest("scope and cidr are required.");
        }
        if (req.getScope() == Scope.ROLE && (req.getRoleName() == null || req.getRoleName().isBlank())) {
            throw AppException.badRequest("roleName is required for scope=ROLE.");
        }
        if (req.getScope() == Scope.USER && req.getUserId() == null) {
            throw AppException.badRequest("userId is required for scope=USER.");
        }
        parseCidr(req.getCidr());       // validates
        IpWhitelistRule row = req.getId() == null
                ? new IpWhitelistRule()
                : repo.findById(req.getId()).orElseThrow(() -> AppException.notFound("IpWhitelistRule", req.getId()));
        row.setScope(req.getScope());
        row.setMode(req.getMode() == null ? IpWhitelistRule.Mode.ALLOW : req.getMode());
        row.setRoleName(req.getRoleName());
        row.setUserId(req.getUserId());
        row.setCidr(req.getCidr().trim());
        row.setLabel(req.getLabel());
        row.setEnabled(req.isEnabled());
        return repo.save(row);
    }

    @Transactional
    public void delete(Long id) {
        IpWhitelistRule r = repo.findById(id).orElseThrow(() -> AppException.notFound("IpWhitelistRule", id));
        r.setIsDeleted(true);
        repo.save(r);
    }

    // ── Evaluation ──

    /**
     * Returns true when the caller's IP satisfies every configured scope.
     * Called by the login-success path and (for USER + ROLE scopes) by
     * the per-request filter once the principal is known.
     */
    @Transactional(readOnly = true)
    public boolean isAllowed(String remoteIp, Long userId, Set<String> roleNames) {
        if (remoteIp == null || remoteIp.isBlank()) return false;

        List<IpWhitelistRule> global = repo.findAllByScopeAndEnabledTrueAndIsDeletedFalse(Scope.GLOBAL);
        if (!global.isEmpty() && !matchesAny(remoteIp, global)) return false;

        if (roleNames != null && !roleNames.isEmpty()) {
            List<IpWhitelistRule> roleRules = repo
                    .findAllByScopeAndRoleNameInAndEnabledTrueAndIsDeletedFalse(Scope.ROLE, roleNames);
            if (!roleRules.isEmpty() && !matchesAny(remoteIp, roleRules)) return false;
        }

        if (userId != null) {
            List<IpWhitelistRule> userRules = repo
                    .findAllByScopeAndUserIdAndEnabledTrueAndIsDeletedFalse(Scope.USER, userId);
            if (!userRules.isEmpty() && !matchesAny(remoteIp, userRules)) return false;
        }
        return true;
    }

    /**
     * Pre-auth gate: on the login endpoint we know the IP but not
     * necessarily the user. Only GLOBAL rules apply here.
     */
    @Transactional(readOnly = true)
    public boolean isAllowedPreAuth(String remoteIp) {
        if (remoteIp == null || remoteIp.isBlank()) return false;
        List<IpWhitelistRule> global = repo.findAllByScopeAndEnabledTrueAndIsDeletedFalse(Scope.GLOBAL);
        if (global.isEmpty()) return true;
        return matchesAny(remoteIp, global);
    }

    private boolean matchesAny(String ip, List<IpWhitelistRule> rules) {
        for (IpWhitelistRule r : rules) {
            if (r.getMode() != IpWhitelistRule.Mode.ALLOW) continue;    // DENY unused for now
            try {
                if (inRange(ip, r.getCidr())) return true;
            } catch (Exception e) {
                log.warn("Skipping bad CIDR \"{}\" on rule id={}: {}", r.getCidr(), r.getId(), e.getMessage());
            }
        }
        return false;
    }

    // ── CIDR arithmetic (IPv4 + IPv6, no external lib) ──

    private boolean inRange(String ip, String cidr) throws UnknownHostException {
        int slash = cidr.indexOf('/');
        String base = slash < 0 ? cidr : cidr.substring(0, slash);
        int prefix  = slash < 0 ? (base.contains(":") ? 128 : 32) : Integer.parseInt(cidr.substring(slash + 1));

        byte[] ipBytes   = InetAddress.getByName(ip).getAddress();
        byte[] baseBytes = InetAddress.getByName(base).getAddress();
        if (ipBytes.length != baseBytes.length) return false;

        int fullBytes = prefix / 8;
        int remBits   = prefix % 8;
        for (int i = 0; i < fullBytes; i++) {
            if (ipBytes[i] != baseBytes[i]) return false;
        }
        if (remBits > 0 && fullBytes < ipBytes.length) {
            int mask = (0xff << (8 - remBits)) & 0xff;
            if ((ipBytes[fullBytes] & mask) != (baseBytes[fullBytes] & mask)) return false;
        }
        return true;
    }

    private void parseCidr(String cidr) {
        try { inRange("0.0.0.0", cidr); }
        catch (Exception e) {
            // Allow IPv6 — retry
            try { inRange("::1", cidr); }
            catch (Exception e2) {
                throw AppException.badRequest("Invalid CIDR: " + cidr);
            }
        }
    }
}
