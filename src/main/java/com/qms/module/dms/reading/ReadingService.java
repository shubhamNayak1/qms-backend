package com.qms.module.dms.reading;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.dms.access.*;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.entity.DocumentDownloadLog;
import com.qms.module.dms.enums.DocumentStatus;
import com.qms.module.dms.event.DocumentEvent;
import com.qms.module.dms.repository.DocumentDownloadLogRepository;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.service.DocumentAccessService;
import com.qms.module.user.entity.User;
import com.qms.module.user.entity.UserGroup;
import com.qms.module.user.entity.UserGroupMember;
import com.qms.module.user.repository.UserGroupMemberRepository;
import com.qms.module.user.repository.UserGroupRepository;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Who must read a document, who did, and who is late. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReadingService {

    private final ReadingRuleRepository         rules;
    private final ReadingRepository             readings;
    private final DocumentRepository            documents;
    private final DocumentDownloadLogRepository downloads;
    private final DocumentAccessService         access;
    private final DmsAccess                     permissions;
    private final DmsPeople                     people;
    private final UserGroupRepository           groups;
    private final UserGroupMemberRepository     members;
    private final ApplicationEventPublisher     events;

    public record Add(@NotNull(message = "Choose who must read it") ReadingRule.Kind kind, Long targetId, String department,
                      @NotNull(message = "Enter the number of days") @Min(value = 1, message = "Allow at least 1 day")
                      @Max(value = 180, message = "Allow at most 180 days") Integer days) {}
    public record RuleView(Long id, ReadingRule.Kind kind, String name, Integer days, String addedByName) {}
    /** @param state READ, OPEN, LATE or NO_ACCESS (on the list, but may not open the document) */
    public record PersonView(Long userId, String name, String department, String state, LocalDate dueOn, LocalDateTime readAt) {}
    public record View(boolean mayEdit, List<RuleView> rules, List<PersonView> people) {}

    public View of(Long documentId) {
        Document doc = readable(documentId);
        permissions.requireHistory(doc);
        return view(doc);
    }

    private View view(Document doc) {
        List<ReadingRule> now = rules.findByDocNumberAndEndedAtIsNullOrderByIdAsc(doc.getDocNumber());
        LocalDate today = today();
        List<PersonView> list = new ArrayList<>(readings.findByDocumentIdOrderByUserNameAsc(doc.getId()).stream()
                .filter(r -> r.getEndedAt() == null || r.getReadAt() != null)
                .map(r -> new PersonView(r.getUserId(), r.getUserName(), r.getDepartment(),
                        r.getReadAt() != null ? "READ" : r.getDueOn().isBefore(today) ? "LATE" : "OPEN", r.getDueOn(), r.getReadAt())).toList());
        if (isAsked(doc)) {
            covered(now).keySet().stream().filter(u -> !access.canReadInUse(doc, u))
                    .forEach(u -> list.add(new PersonView(u.getId(), DmsPeople.nameOf(u), u.getDepartment(), "NO_ACCESS", null, null)));
        }
        return new View(mayEdit(doc), now.stream().map(r -> new RuleView(r.getId(), r.getKind(), r.getTargetName(), r.getDays(), r.getAddedByName())).toList(), list);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional
    public View add(Long documentId, Add req) {
        Document doc = requireEdit(documentId);
        Long id = req.kind() == ReadingRule.Kind.DEPARTMENT ? null : req.targetId();
        String name = switch (req.kind()) {
            case PERSON -> DmsPeople.nameOf(people.findActive(id).orElseThrow(() -> AppException.badRequest("Choose an active person.")));
            case GROUP -> groups.findByIdAndIsDeletedFalse(id == null ? -1L : id).filter(g -> Boolean.TRUE.equals(g.getIsActive())).map(UserGroup::getName)
                    .orElseThrow(() -> AppException.badRequest("Choose an active group."));
            case DEPARTMENT -> Optional.ofNullable(req.department()).map(String::trim).filter(s -> !s.isEmpty())
                    .orElseThrow(() -> AppException.badRequest("Choose a department."));
        };
        if (rules.findByDocNumberAndEndedAtIsNullOrderByIdAsc(doc.getDocNumber()).stream()
                .anyMatch(r -> r.getKind() == req.kind() && Objects.equals(r.getTargetId(), id) && r.getTargetName().equalsIgnoreCase(name))) {
            throw AppException.badRequest(name + " is already on the list.");
        }
        ReadingRule rule = rules.save(ReadingRule.builder().docNumber(doc.getDocNumber()).kind(req.kind()).targetId(id).targetName(name).days(req.days())
                .addedByName(Me.name()).addedAt(ZoneIds.nowApp()).build());
        audit(documentId, name + " must read " + doc.getDocNumber() + " within " + req.days() + " days");
        bringUpToDate(doc.getDocNumber());
        // People who were asked before get the shorter time as well.
        LocalDate by = today().plusDays(req.days());
        covered(List.of(rule)).keySet().forEach(u -> openFor(documentId, u.getId()).filter(r -> r.getDueOn().isAfter(by)).ifPresent(r -> { r.setDueOn(by); readings.save(r); }));
        return view(doc);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.DOCUMENT, entityType = "Document", entityIdArgIndex = 0, captureNewValue = false)
    @Transactional
    public View end(Long documentId, Long ruleId, String reason) {
        Document doc = requireEdit(documentId);
        ReadingRule rule = rules.findByDocNumberAndEndedAtIsNullOrderByIdAsc(doc.getDocNumber()).stream().filter(r -> r.getId().equals(ruleId)).findFirst()
                .orElseThrow(() -> AppException.notFound("Entry", ruleId));
        rule.setEndedAt(ZoneIds.nowApp());
        rule.setEndedByName(Me.name());
        rule.setEndReason(reason.trim());
        rules.saveAndFlush(rule);
        audit(documentId, rule.getTargetName() + " need not read " + doc.getDocNumber() + " any more. Reason: " + reason.trim());
        bringUpToDate(doc.getDocNumber());
        return view(doc);
    }

    /** Versions people read: the one in use, and an approved one so that everybody knows it by its effective date. */
    private static boolean isAsked(Document d) { return d.isEffective() || d.getStatus() == DocumentStatus.APPROVED; }

    /**
     * Asks everyone on the list who was not asked yet to read the version in use and an approved
     * one, and ends what nobody needs any more. Runs when a version is approved, gets its effective
     * date or becomes effective, when the list changes, and every night for people who joined or left.
     */
    @Transactional
    public void bringUpToDate(String docNumber) {
        LocalDateTime now = ZoneIds.nowApp();
        Map<User, Integer> wanted = null;
        for (Document v : documents.findAllVersionsByDocNumber(docNumber)) {
            if (!isAsked(v)) {
                readings.findByDocumentIdOrderByUserNameAsc(v.getId()).stream().filter(Reading::isOpen).forEach(r -> end(r, now, "This version is no longer in use"));
                continue;
            }
            if (wanted == null) wanted = covered(rules.findByDocNumberAndEndedAtIsNullOrderByIdAsc(docNumber));
            ask(v, wanted, now);
        }
    }

    private void ask(Document doc, Map<User, Integer> wanted, LocalDateTime now) {
        Map<Long, Reading> asked = readings.findByDocumentIdOrderByUserNameAsc(doc.getId()).stream().collect(Collectors.toMap(Reading::getUserId, Function.identity()));
        Set<Long> told = new LinkedHashSet<>(), keep = new HashSet<>();
        // Before the effective date, the day before it is the last day.
        LocalDate last = doc.isEffective() || doc.getEffectiveDate() == null || !doc.getEffectiveDate().isAfter(now.toLocalDate()) ? null : doc.getEffectiveDate().minusDays(1);
        wanted.forEach((u, days) -> {
            if (!access.canReadInUse(doc, u)) return;
            keep.add(u.getId());
            Reading r = asked.get(u.getId());
            if (r != null && r.getEndedAt() == null) {
                if (last != null && r.isOpen() && r.getDueOn().isAfter(last)) { r.setDueOn(last); readings.save(r); }
                return;
            }
            if (r == null) r = Reading.builder().documentId(doc.getId()).docNumber(doc.getDocNumber()).version(doc.getVersion()).userId(u.getId()).build();
            LocalDate due = now.toLocalDate().plusDays(days);
            r.setUserName(DmsPeople.nameOf(u));
            r.setDepartment(u.getDepartment());
            r.setAskedAt(now);
            r.setDueOn(last != null && last.isBefore(due) ? last : due);
            r.setEndedAt(null);
            r.setEndReason(null);
            if (r.getReadAt() == null) r.setReadAt(confirmed(doc.getId(), u.getId()));
            readings.save(r);
            if (r.getReadAt() == null) told.add(u.getId());
        });
        asked.values().stream().filter(r -> r.isOpen() && !keep.contains(r.getUserId())).forEach(r -> end(r, now, "Not on the reading list any more"));
        if (!told.isEmpty()) events.publishEvent(new DocumentEvent(DocumentEvent.Kind.READ_ASKED, doc.getId(), null, doc.getChangeSummary(), told));
    }

    /** Everyone who was asked to read this version, whether they did or not. */
    public List<Reading> askedFor(Long documentId) {
        return readings.findByDocumentIdOrderByUserNameAsc(documentId).stream().filter(r -> r.getEndedAt() == null).toList();
    }

    /** This person confirmed reading the version. */
    @Transactional
    public void confirm(Long documentId, Long userId, LocalDateTime at) {
        readings.findByDocumentIdAndUserId(documentId, userId).filter(r -> r.getReadAt() == null).ifPresent(r -> { r.setReadAt(at); readings.save(r); });
    }

    /** What this person still has to confirm for this version, if anything. */
    public Optional<Reading> openFor(Long documentId, Long userId) {
        return userId == null ? Optional.empty() : readings.findByDocumentIdAndUserId(documentId, userId).filter(Reading::isOpen);
    }

    /** Whether this person was asked to read this version, read or not. */
    public boolean wasAsked(Long documentId, Long userId) {
        return userId != null && readings.findByDocumentIdAndUserId(documentId, userId).filter(r -> r.getEndedAt() == null).isPresent();
    }

    public List<Reading> openOf(Long userId) { return userId == null ? List.of() : readings.findOpenOf(userId); }

    // ── Helpers ──────────────────────────────────────────────

    /** Everyone the rules name, with the shortest time any of them gives. */
    private Map<User, Integer> covered(List<ReadingRule> list) {
        Map<User, Integer> out = new LinkedHashMap<>();
        if (list.isEmpty()) return out;
        List<User> all = people.active();
        for (ReadingRule r : list) {
            Set<Long> group = r.getKind() != ReadingRule.Kind.GROUP ? Set.of()
                    : groups.findByIdAndIsDeletedFalse(r.getTargetId()).filter(g -> Boolean.TRUE.equals(g.getIsActive())).isEmpty() ? Set.of()
                    : members.findByGroup_IdAndRemovedAtIsNullOrderByRoleInGroupDescAddedAtAsc(r.getTargetId()).stream().map(UserGroupMember::getUserId).collect(Collectors.toSet());
            for (User u : all) {
                boolean in = switch (r.getKind()) {
                    case PERSON -> u.getId().equals(r.getTargetId());
                    case GROUP -> group.contains(u.getId());
                    case DEPARTMENT -> access.departmentsOf(u).contains(r.getTargetName().toLowerCase(Locale.ROOT));
                };
                if (in) out.merge(u, r.getDays(), Math::min);
            }
        }
        return out;
    }

    private LocalDateTime confirmed(Long documentId, Long userId) {
        return downloads.findByDocumentAndUser(documentId, userId).stream().map(DocumentDownloadLog::getAcknowledgedAt).filter(Objects::nonNull)
                .min(Comparator.naturalOrder()).orElse(null);
    }

    private void end(Reading r, LocalDateTime now, String why) {
        r.setEndedAt(now);
        r.setEndReason(why);
        readings.save(r);
    }

    private boolean mayEdit(Document d) { return !d.isTerminal() && permissions.mayWork(d); }

    private Document requireEdit(Long id) {
        Document doc = readable(id);
        if (!mayEdit(doc)) throw DmsAccess.missing(DmsAction.UPDATE);
        return doc;
    }

    private Document readable(Long id) { return access.requireReadable(documents.findById(id).orElseThrow(() -> AppException.notFound("Document", id))); }

    private static LocalDate today() { return LocalDate.now(ZoneIds.app()); }

    private static void audit(Long id, String text) { AuditContextHolder.set(AuditContext.builder().entityId(id).description(text).build()); }
}
