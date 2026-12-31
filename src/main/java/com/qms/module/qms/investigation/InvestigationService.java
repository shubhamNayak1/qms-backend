package com.qms.module.qms.investigation;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.audit.service.AuditValueSerializer;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.common.service.QmsRecordGuard;
import com.qms.module.qms.common.service.QmsRecordLookupService;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import com.qms.module.org.service.OrgSecurityService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * The investigation of a record. It has to be finished {@value #DAYS} days after it starts.
 * QA, the head of the record's department and whoever holds the record at its current stage
 * set it up; the lead and the team fill it in, whatever stage the record is at.
 */
@Service
@RequiredArgsConstructor
public class InvestigationService {

    static final int DAYS = 7;
    private static final Set<QmsRecordType> TYPES = EnumSet.of(QmsRecordType.DEVIATION, QmsRecordType.INCIDENT,
            QmsRecordType.MARKET_COMPLAINT, QmsRecordType.CAPA);
    private static final List<String> VECTORS = List.of("MAN", "MACHINE", "MATERIAL", "METHOD", "ENVIRONMENT", "MEASUREMENT");

    private final InvestigationRepository repo;
    private final QmsRecordLookupService  records;
    private final QmsAccess               access;
    private final QmsRecordGuard          guard;
    private final OrgSecurityService      org;
    private final UserRepository          users;
    private final ObjectMapper            json;
    private final AuditValueSerializer    audit;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public record Member(Long id, String name, String role) {}

    public record Input(Long leadId, List<Member> team, Map<String, List<String>> causes, List<String> whys, String rootCause) {}

    /** {@code needed}: a major or critical deviation has to be investigated. {@code mayStaff}: may choose lead and team. */
    public record View(Long id, Long leadId, String leadName, List<Member> team, Map<String, List<String>> causes, List<String> whys,
                       String rootCause, LocalDate startedOn, LocalDate dueOn, boolean late, LocalDateTime completedAt, String completedBy,
                       boolean needed, boolean mayStaff, boolean mayEdit) {}

    @Transactional(readOnly = true)
    public View get(QmsRecordType type, Long recordId) {
        QmsRecord r = record(type, recordId);
        return view(r, repo.findByRecordTypeAndRecordId(type, recordId).orElse(null));
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "Investigation", description = "Investigation saved")
    @Transactional
    public View save(QmsRecordType type, Long recordId, Input in) {
        guard.requireNotSystemAccount();
        QmsRecord r = record(type, recordId);
        Investigation i = repo.findByRecordTypeAndRecordId(type, recordId).orElse(null);
        boolean staff = mayStaff(r);
        if (i == null ? !staff : !mayEdit(r, i)) throw AppException.forbidden(i == null
                ? "The investigation is set up by QA or the person who has the record now." : "Only the investigation team and QA can change this.");
        if (i != null && i.getCompletedAt() != null) throw AppException.badRequest("This investigation is finished.");

        if (i == null) {
            i = new Investigation();
            i.setRecordType(type);
            i.setRecordId(recordId);
            i.setStartedOn(ZoneIds.nowApp().toLocalDate());
            i.setDueOn(i.getStartedOn().plusDays(DAYS));
        }
        note(r, "Investigation of " + r.getRecordNumber() + " saved", i);
        if (staff) {
            if (in.leadId() == null) throw AppException.badRequest("Choose who leads the investigation.");
            User lead = user(in.leadId());
            i.setLeadId(lead.getId());
            i.setLeadName(lead.getFullName());
            Map<Long, Member> team = new LinkedHashMap<>();
            for (Member m : in.team() == null ? List.<Member>of() : in.team()) {
                if (m.id() == null || m.id().equals(lead.getId())) continue;
                team.put(m.id(), new Member(m.id(), user(m.id()).getFullName(), clean(m.role())));
            }
            i.setTeam(write(new ArrayList<>(team.values())));
            i.getMemberIds().clear();
            i.getMemberIds().add(lead.getId());
            i.getMemberIds().addAll(team.keySet());
        }
        Map<String, List<String>> causes = new LinkedHashMap<>();
        for (String v : VECTORS) {
            List<String> list = lines(in.causes() == null ? null : in.causes().get(v));
            if (!list.isEmpty()) causes.put(v, list);
        }
        i.setCauses(write(causes));
        i.setWhys(write(lines(in.whys())));
        i.setRootCause(clean(in.rootCause()));
        return view(r, repo.save(i));
    }

    @Audited(action = AuditAction.CLOSE, module = AuditModule.QMS, entityType = "Investigation", description = "Investigation finished")
    @Transactional
    public View complete(QmsRecordType type, Long recordId) {
        guard.requireNotSystemAccount();
        QmsRecord r = record(type, recordId);
        Investigation i = repo.findByRecordTypeAndRecordId(type, recordId).orElseThrow(() -> AppException.badRequest("There is no investigation yet."));
        if (!mayEdit(r, i)) throw AppException.forbidden("Only the investigation team and QA can finish it.");
        if (i.getCompletedAt() != null) throw AppException.badRequest("This investigation is finished.");
        if (i.getRootCause() == null) throw AppException.badRequest("Write down the root cause first.");
        if ("{}".equals(i.getCauses()) && "[]".equals(i.getWhys())) throw AppException.badRequest("Fill in the cause-and-effect diagram or the 5 whys first.");
        note(r, "Investigation of " + r.getRecordNumber() + " finished", i);
        i.setCompletedAt(ZoneIds.nowApp());
        i.setCompletedBy(me().getFullName());
        return view(r, repo.save(i));
    }

    /** For printouts and reports. Empty when the record was not investigated. */
    @Transactional(readOnly = true)
    public Optional<View> find(QmsRecordType type, Long recordId) {
        return repo.findByRecordTypeAndRecordId(type, recordId).map(i -> view(null, i));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> people() {
        return jdbc.queryForList("""
                SELECT u.id AS "id", TRIM(CONCAT(u.first_name, ' ', u.last_name)) AS "name", u.username AS "username", d.name AS "department"
                  FROM users u LEFT JOIN departments d ON d.id = u.department_id
                 WHERE u.is_deleted = FALSE AND u.is_active AND NOT COALESCE(u.is_system, FALSE) ORDER BY 2""");
    }

    // ── Who may ──

    private boolean mayStaff(QmsRecord r) {
        if (r == null || QmsAccess.isFinished(r.getStatus()) || r.getStatus() == QmsStatus.DRAFT || r.getStatus() == QmsStatus.REJECTED) return false;
        var me = access.me();
        if (me.systemAccount()) return false;
        if (me.has(r.getRecordType(), QmsAction.QA_EVALUATION)) return true;
        if (me.has(r.getRecordType(), QmsAction.DEPT_APPROVAL) && me.inDepartment(r.getDepartmentId())) return true;
        try { access.requireEdit(r); return true; } catch (AppException e) { return false; }
    }

    private boolean mayEdit(QmsRecord r, Investigation i) {
        if (r == null || QmsAccess.isFinished(r.getStatus())) return false;
        Long me = me().getId();
        return mayStaff(r) || (!access.me().systemAccount() && (me.equals(i.getLeadId()) || team(i).stream().anyMatch(m -> me.equals(m.id()))));
    }

    // ── Helpers ──

    private QmsRecord record(QmsRecordType type, Long id) {
        if (!TYPES.contains(type)) throw AppException.badRequest("This record type has no investigation.");
        return records.findByTypeAndId(type, id);
    }

    private View view(QmsRecord r, Investigation i) {
        boolean needed = r != null && r.getRecordType() == QmsRecordType.DEVIATION && r.getCategory() != null
                && Set.of("major", "critical").contains(r.getCategory().trim().toLowerCase());
        if (i == null) return new View(null, null, null, List.of(), Map.of(), List.of(), null, null, null, false, null, null, needed, mayStaff(r), false);
        LocalDate end = i.getCompletedAt() == null ? ZoneIds.nowApp().toLocalDate() : i.getCompletedAt().toLocalDate();
        boolean open = i.getCompletedAt() == null && r != null;
        return new View(i.getId(), i.getLeadId(), i.getLeadName(), team(i), read(i.getCauses(), new TypeReference<>() {}), read(i.getWhys(), new TypeReference<>() {}),
                i.getRootCause(), i.getStartedOn(), i.getDueOn(), end.isAfter(i.getDueOn()), i.getCompletedAt(), i.getCompletedBy(),
                needed, open && mayStaff(r), open && mayEdit(r, i));
    }

    private void note(QmsRecord r, String what, Investigation before) {
        AuditContextHolder.set(AuditContext.builder().entityType(r.getRecordType().name()).entityId(r.getId()).description(what)
                .oldValue(before.getId() == null ? null : audit.serialize(before)).build());
    }

    private List<Member> team(Investigation i) { return read(i.getTeam(), new TypeReference<>() {}); }

    private User me() { return org.currentUser().orElseThrow(() -> AppException.forbidden("Authentication required.")); }

    private User user(Long id) {
        return users.findById(id).filter(u -> Boolean.TRUE.equals(u.getIsActive())).orElseThrow(() -> AppException.badRequest("Choose an active user."));
    }

    private static String clean(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    private static List<String> lines(List<String> in) {
        return in == null ? List.of() : in.stream().map(InvestigationService::clean).filter(Objects::nonNull).toList();
    }

    private String write(Object o) {
        try { return json.writeValueAsString(o); } catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    private <T> T read(String s, TypeReference<T> type) {
        try { return json.readValue(s, type); } catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }
}
