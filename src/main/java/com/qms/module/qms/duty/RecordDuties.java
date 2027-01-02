package com.qms.module.qms.duty;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.audit.service.RecordChangeLogService;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.capa.repository.CapaRepository;
import com.qms.module.qms.changecontrol.entity.ChangeControl;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.qms.common.access.QmsActor;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.common.service.QmsRecordGuard;
import com.qms.module.qms.common.service.QmsRecordLookupService;
import com.qms.module.qms.complaint.entity.MarketComplaint;
import com.qms.module.user.entity.User;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.qms.common.enums.QmsStatus.*;

/**
 * What a record asks for besides its workflow steps: a decision about the CAPA, the notices a change
 * promises, the report a complaint owes the authority, and the end of a temporary change. One place says
 * what is open, who may record it and whether the record can close without it; the record screen, the
 * bell, the mails and the closing check all ask here.
 */
@Service
@RequiredArgsConstructor
public class RecordDuties {

    public enum Key {
        CAPA, CUSTOMER, REGULATORY, AUTHORITY, TEMPORARY, EFFECT_PLAN, EFFECT_CHECK, EFFECT_CAPA;

        /** Asked for when its date is near, not at once. */
        public boolean waitsForItsDate() { return this == TEMPORARY || this == EFFECT_CHECK; }

        /** Part of closing the record, so it needs no mail or bell of its own. */
        public boolean onRecordOnly() { return this == CAPA || this == EFFECT_PLAN; }
    }

    /** {@code mine}: the signed-in person may record it. */
    public record Duty(Key key, String text, LocalDate due, boolean beforeClosing, boolean mine) {}

    /** A duty that is done, for the record screen and the PDF. */
    public record Fact(String label, String text) {}

    /** What the person fills in. {@code outcome}: how a temporary change ended (BACK, PERMANENT), whether an effectiveness check
     *  is needed (NEEDED, NOT_NEEDED) and what it found (EFFECTIVE, NOT_EFFECTIVE). */
    public record Done(LocalDate date, String note, String outcome) {}

    private static final String PLAN_TEXT = "Decide whether this change gets an effectiveness check after closing";

    /** The change is approved and not closed yet. */
    private static final Set<QmsStatus> APPROVED_CHANGE = EnumSet.of(
            PENDING_ATTACHMENTS, PENDING_CLOSURE, PENDING_CLOSURE_HOD, PENDING_VERIFICATION, PENDING_FINAL_CLOSURE);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private final CapaRepository         capas;
    private final QmsAccess              access;
    private final QmsRecordLookupService records;
    private final QmsRecordGuard         guard;
    private final OrgSecurityService     org;
    private final RecordChangeLogService changeLog;
    private final EntityManager          em;

    // ── What is open ──────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<Duty> open(QmsRecord r) {
        QmsActor me = access.me();
        return openAt(r, r.getStatus()).stream().map(d -> new Duty(d.key(), d.text(), d.due(), d.beforeClosing(),
                may(me, r, d.key()) || (d.key() == Key.CAPA && mayEdit(r)))).toList();
    }

    /** As if the record were at this status; nobody's in particular. */
    public List<Duty> openAt(QmsRecord r, QmsStatus at) {
        List<Duty> out = new ArrayList<>();
        if (at == DRAFT || at == CANCELLED || at == REJECTED) return out;
        boolean running = !QmsAccess.isFinished(at);
        if (running && r instanceof CapaFlag c && capaMissing(r, c)) {
            out.add(new Duty(Key.CAPA, capaText(c), null, true, false));
        }
        if (r instanceof MarketComplaint mc && running && reportOwed(mc)) {
            out.add(new Duty(Key.AUTHORITY, "Report the complaint to the authority", mc.reportDue(), true, false));
        }
        if (r instanceof ChangeControl cc) {
            if (APPROVED_CHANGE.contains(at) && customerOwed(cc))   out.add(new Duty(Key.CUSTOMER, customerText(cc), null, true, false));
            if (APPROVED_CHANGE.contains(at) && regulatoryOwed(cc)) out.add(new Duty(Key.REGULATORY, regulatoryText(cc), null, true, false));
            if ((at == CLOSED || APPROVED_CHANGE.contains(at)) && temporaryRuns(cc)) {
                out.add(new Duty(Key.TEMPORARY, "End the temporary change", cc.temporaryEnd(), false, false));
            }
            if (APPROVED_CHANGE.contains(at) && cc.getEffectivenessNeeded() == null) out.add(new Duty(Key.EFFECT_PLAN, PLAN_TEXT, null, true, false));
            if (at == CLOSED && Boolean.TRUE.equals(cc.getEffectivenessNeeded()) && cc.getEffectivenessResult() == null)
                out.add(new Duty(Key.EFFECT_CHECK, "Check whether the change is effective: " + cc.getEffectivenessPlanNote(), cc.getEffectivenessDue(), false, false));
            if (at == CLOSED && owesEffectCapa(cc)) out.add(new Duty(Key.EFFECT_CAPA, "The change was not effective: raise a CAPA", null, false, false));
        }
        return out;
    }

    /** Nothing that was promised may be left behind in a closed record. */
    public void requireDoneForClosing(QmsRecord r) {
        List<String> left = new ArrayList<>();
        if (r instanceof CapaFlag c && capaMissing(r, c)) left.add(capaText(c));
        if (r instanceof MarketComplaint mc && reportOwed(mc)) left.add("Report the complaint to the authority");
        if (r instanceof ChangeControl cc) {
            if (customerOwed(cc))   left.add(customerText(cc));
            if (regulatoryOwed(cc)) left.add(regulatoryText(cc));
            if (cc.getEffectivenessNeeded() == null) left.add(PLAN_TEXT);
        }
        if (!left.isEmpty()) throw AppException.badRequest("This record cannot be closed yet. Still to do: " + String.join("; ", left) + ".");
    }

    /** Notices, reports and temporary changes still open on any record, for the bell and the mails. */
    @Transactional(readOnly = true)
    public Map<QmsRecord, List<Duty>> allOpen() {
        List<QmsRecord> found = new ArrayList<>();
        found.addAll(em.createQuery("SELECT c FROM ChangeControl c WHERE c.isDeleted = false AND (c.customerNotificationRequired = true "
                + "OR c.regulatoryNotificationRequired = true OR c.effectivenessNeeded = true OR (LOWER(c.changeCategory) = 'temporary' AND c.temporaryEndedOn IS NULL))", ChangeControl.class).getResultList());
        found.addAll(em.createQuery("SELECT m FROM MarketComplaint m WHERE m.isDeleted = false AND m.reportableToAuthority = true "
                + "AND m.authorityReportDate IS NULL", MarketComplaint.class).getResultList());
        Map<QmsRecord, List<Duty>> out = new LinkedHashMap<>();
        for (QmsRecord r : found) {
            List<Duty> duties = openAt(r, r.getStatus()).stream().filter(d -> !d.key().onRecordOnly()).toList();
            if (!duties.isEmpty()) out.put(r, duties);
        }
        return out;
    }

    /** Who may record it; also who is asked to do it. */
    public static boolean may(QmsActor me, QmsRecord r, Key key) {
        QmsRecordType t = r.getRecordType();
        return switch (key) {
            case CAPA, AUTHORITY      -> me.has(t, QmsAction.QA_EVALUATION);
            case CUSTOMER, REGULATORY -> me.has(t, QmsAction.MARK_NOTIFICATION_SENT);
            case EFFECT_PLAN          -> me.has(t, QmsAction.QA_VERIFICATION) || me.has(t, QmsAction.HEAD_QA_CLOSURE);
            case EFFECT_CHECK         -> me.has(t, QmsAction.QA_VERIFICATION) && !isResponsible(me, r);   // not by whoever made the change
            case EFFECT_CAPA          -> me.has(t, QmsAction.RAISE_CAPA);
            case TEMPORARY            -> me.has(t, QmsAction.QA_VERIFICATION)
                    || isResponsible(me, r);
        };
    }

    private static boolean isResponsible(QmsActor me, QmsRecord r) {
        return me.id() != null && (me.id().equals(r.getRaisedById()) || me.id().equals(r.getAssignedToId()));
    }

    // ── The CAPA of a record ──────────────────────────────────

    /** The CAPA that deals with this record, or null. A cancelled one, or a number that does not exist, is none. */
    public String liveCapa(QmsRecordType type, Long id, String noted) {
        if (noted != null && !noted.isBlank()) {
            var c = capas.findByRecordNumberAndIsDeletedFalse(noted.trim());
            if (c.isPresent() && c.get().getStatus() != CANCELLED) return c.get().getRecordNumber();
        }
        return raisedCapa(type, id);
    }

    public String liveCapa(QmsRecord r) {
        String noted = r instanceof CapaFlag c ? c.capaNumber() : r instanceof ChangeControl cc ? cc.getLinkedCapaNumber() : null;
        return liveCapa(r.getRecordType(), r.getId(), noted);
    }

    /** One CAPA per record. */
    public void requireNoCapa(QmsRecord r) {
        String has = liveCapa(r);
        if (has != null) throw AppException.badRequest("This record already has " + has + ".");
    }

    /** A change found not effective needs its own CAPA, also when the change came from one. */
    public boolean owesEffectCapa(ChangeControl cc) {
        if (!"NOT_EFFECTIVE".equals(cc.getEffectivenessResult())) return false;
        return blank(cc.getEffectivenessCapaNumber())
                || capas.findByRecordNumberAndIsDeletedFalse(cc.getEffectivenessCapaNumber()).filter(c -> c.getStatus() != CANCELLED).isEmpty();
    }

    private String raisedCapa(QmsRecordType type, Long id) {
        return capas.findFirstByParentRecordTypeAndParentRecordIdAndStatusNotAndIsDeletedFalseOrderByIdDesc(type.name(), id, CANCELLED)
                .map(QmsRecord::getRecordNumber).orElse(null);
    }

    private boolean capaMissing(QmsRecord r, CapaFlag c) { return Boolean.TRUE.equals(c.getCapaRequired()) && liveCapa(r) == null; }

    private static String capaText(CapaFlag c) {
        return blank(c.capaNumber()) ? "Raise the CAPA that is required, or give the reason why none is needed"
                : c.capaNumber() + " is cancelled or does not exist: raise another CAPA, or give the reason why none is needed";
    }

    // ── Recording it ──────────────────────────────────────────

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS, entityType = "QmsRecord")
    @Transactional
    public Done done(QmsRecordType type, Long id, Key key, Done in) {
        guard.requireNotSystemAccount();
        QmsRecord r = records.findByTypeAndId(type, id);
        access.requireView(r);
        Duty duty = openAt(r, r.getStatus()).stream().filter(d -> d.key() == key).findFirst().orElse(null);
        boolean withdrawCapa = key == Key.CAPA && r instanceof CapaFlag c && Boolean.TRUE.equals(c.getCapaRequired()) && !QmsAccess.isFinished(r.getStatus());
        if (duty == null && !withdrawCapa) throw AppException.badRequest("There is nothing to record here any more. Please refresh the record.");
        if (!may(access.me(), r, key) && !(key == Key.CAPA && mayEdit(r))) {
            throw AppException.forbidden(key == Key.EFFECT_CHECK && isResponsible(access.me(), r)
                    ? "You are responsible for this change, so someone else has to check whether it is effective." : "You don't have the permission to record this.");
        }
        String by = org.currentUser().map(User::getFullName).orElse("SYSTEM");
        Map<String, Object> before = new LinkedHashMap<>(), after = new LinkedHashMap<>();
        String what;
        switch (key) {
            case CAPA -> {
                CapaFlag c = (CapaFlag) r;
                String raised = raisedCapa(type, id);
                if (raised != null) throw AppException.badRequest("This record already has " + raised + ". Cancel that CAPA first if it is not needed.");
                String why = note(in, "The reason", 4000);
                before.put("capaRequired", true);
                before.put("linkedCapa", c.capaNumber());
                c.setCapaRequired(false);
                c.capaNumber(null);
                c.setCapaNotNeededReason(why);
                c.setCapaNotNeededBy(by);
                after.put("capaRequired", false);
                after.put("linkedCapa", null);
                after.put("capaNotNeededReason", why);
                what = "No CAPA needed";
            }
            case CUSTOMER -> {
                ChangeControl cc = (ChangeControl) r;
                cc.setCustomerNotificationSentAt(day(in, r).atStartOfDay());
                cc.setCustomerNotificationNote(note(in, "How the customer was notified", 4000));
                cc.setCustomerNotificationSent(true);
                cc.setCustomerNotificationBy(by);
                after.put("customerNotifiedOn", in.date());
                after.put("customerNotificationNote", cc.getCustomerNotificationNote());
                what = "Customer notified";
            }
            case REGULATORY -> {
                ChangeControl cc = (ChangeControl) r;
                cc.setRegulatoryNotificationSentAt(day(in, r).atStartOfDay());
                cc.setRegulatoryNotificationNote(note(in, "How the authority was notified", 4000));
                cc.setRegulatoryNotificationSent(true);
                cc.setRegulatoryNotificationBy(by);
                after.put("authorityNotifiedOn", in.date());
                after.put("authorityNotificationNote", cc.getRegulatoryNotificationNote());
                what = "Authority notified";
            }
            case AUTHORITY -> {
                MarketComplaint mc = (MarketComplaint) r;
                mc.setAuthorityReportDate(day(in, r));
                mc.setAuthorityReportReference(note(in, "The reference of the report", 100));
                mc.setAuthorityReportBy(by);
                after.put("authorityReportDate", in.date());
                after.put("authorityReportReference", mc.getAuthorityReportReference());
                what = "Complaint reported to the authority";
            }
            case TEMPORARY -> {
                ChangeControl cc = (ChangeControl) r;
                LocalDate on = day(in, r);
                if (cc.temporaryStart() != null && on.isBefore(cc.temporaryStart()))
                    throw AppException.badRequest("The change started on " + DAY.format(cc.temporaryStart()) + ", so it cannot end before that.");
                if (!"BACK".equals(in.outcome()) && !"PERMANENT".equals(in.outcome()))
                    throw AppException.badRequest("Choose how the temporary change ended.");
                cc.setTemporaryEndNote(note(in, "What was done", 4000));
                cc.setTemporaryEndedOn(on);
                cc.setTemporaryEndOutcome(in.outcome());
                cc.setTemporaryEndedBy(by);
                after.put("temporaryEndedOn", on);
                after.put("temporaryEndOutcome", outcome(cc));
                after.put("temporaryEndNote", cc.getTemporaryEndNote());
                what = "Temporary change ended";
            }
            case EFFECT_PLAN -> {
                ChangeControl cc = (ChangeControl) r;
                boolean needed = "NEEDED".equals(in == null ? null : in.outcome());
                if (!needed && !"NOT_NEEDED".equals(in == null ? null : in.outcome())) throw AppException.badRequest("Choose whether the change gets an effectiveness check.");
                if (needed && in.date() == null) throw AppException.badRequest("The date of the check is required.");
                if (needed && in.date().isBefore(LocalDate.now(ZoneIds.app()))) throw AppException.badRequest("The date of the check cannot be in the past.");
                cc.setEffectivenessPlanNote(note(in, needed ? "What will be checked" : "The reason", 4000));
                cc.setEffectivenessNeeded(needed);
                cc.setEffectivenessDue(needed ? in.date() : null);
                cc.setEffectivenessPlanBy(by);
                after.put("effectivenessCheck", needed ? "Needed" : "Not needed");
                after.put("effectivenessCheckDue", cc.getEffectivenessDue());
                after.put("effectivenessPlan", cc.getEffectivenessPlanNote());
                what = needed ? "Effectiveness check planned" : "No effectiveness check needed";
            }
            case EFFECT_CHECK -> {
                ChangeControl cc = (ChangeControl) r;
                LocalDate on = day(in, r);
                if (cc.getClosedDate() != null && on.isBefore(cc.getClosedDate()))
                    throw AppException.badRequest("The change was closed on " + DAY.format(cc.getClosedDate()) + ", so it cannot be checked before that.");
                if (!"EFFECTIVE".equals(in.outcome()) && !"NOT_EFFECTIVE".equals(in.outcome())) throw AppException.badRequest("Choose what the check found.");
                cc.setEffectivenessNote(note(in, "What was checked and found", 4000));
                cc.setEffectivenessResult(in.outcome());
                cc.setEffectivenessCheckedOn(on);
                cc.setEffectivenessCheckedBy(by);
                after.put("effectivenessCheckedOn", on);
                after.put("effectivenessResult", found(cc));
                after.put("effectivenessFinding", cc.getEffectivenessNote());
                what = "Effectiveness checked, " + found(cc);
            }
            default -> throw AppException.badRequest("This is done with Raise CAPA.");
        }
        after.keySet().forEach(k -> before.putIfAbsent(k, null));
        changeLog.logUpdate(type.name(), id, r.getRecordNumber(), before, after, null, null);
        AuditContextHolder.set(AuditContext.builder().entityId(id).entityType(r.getClass().getSimpleName())
                .description(what + ": " + r.getRecordNumber()).build());
        records.save(r);
        return in;
    }

    /** Whoever works on the record at this stage set the switch, so they may take it back as well. */
    private boolean mayEdit(QmsRecord r) {
        try { access.requireEdit(r); return true; } catch (AppException refused) { return false; }
    }

    private static String note(Done in, String what, int max) {
        if (in == null || blank(in.note())) throw AppException.badRequest(what + " is required.");
        String s = in.note().trim();
        if (s.length() > max) throw AppException.badRequest(what + " may have at most " + max + " characters.");
        return s;
    }

    private static LocalDate day(Done in, QmsRecord r) {
        if (in == null || in.date() == null) throw AppException.badRequest("The date is required.");
        if (in.date().isAfter(LocalDate.now(ZoneIds.app()))) throw AppException.badRequest("The date cannot be in the future.");
        LocalDate from = r instanceof MarketComplaint mc && mc.getReceivedDate() != null ? mc.getReceivedDate()
                : r.getCreatedAt() == null ? null : r.getCreatedAt().toLocalDate();
        if (from != null && in.date().isBefore(from)) throw AppException.badRequest("The date cannot be before " + DAY.format(from) + ", when this record began.");
        return in.date();
    }

    // ── What is done ──────────────────────────────────────────

    public List<Fact> facts(QmsRecord r) {
        List<Fact> out = new ArrayList<>();
        if (r instanceof CapaFlag c && !blank(c.getCapaNotNeededReason())) {
            out.add(new Fact("No CAPA needed", c.getCapaNotNeededReason() + by(c.getCapaNotNeededBy())));
        }
        if (r instanceof MarketComplaint mc && Boolean.TRUE.equals(mc.getReportableToAuthority()) && mc.getAuthorityReportDate() != null) {
            LocalDate due = mc.reportDue();
            String late = due != null && mc.getAuthorityReportDate().isAfter(due) ? ", late: it was due on " + DAY.format(due) : "";
            out.add(new Fact("Reported to the authority", DAY.format(mc.getAuthorityReportDate()) + late
                    + (blank(mc.getAuthorityReportReference()) ? "" : ". " + mc.getAuthorityReportReference()) + by(mc.getAuthorityReportBy())));
        }
        if (r instanceof ChangeControl cc) {
            if (Boolean.TRUE.equals(cc.getCustomerNotificationSent())) out.add(new Fact("Customer notified",
                    notice(cc.getCustomerNotificationSentAt(), cc.getCustomerNotificationNote(), cc.getCustomerNotificationBy())));
            if (Boolean.TRUE.equals(cc.getRegulatoryNotificationSent())) out.add(new Fact("Authority notified",
                    notice(cc.getRegulatoryNotificationSentAt(), cc.getRegulatoryNotificationNote(), cc.getRegulatoryNotificationBy())));
            if (cc.getTemporaryEndedOn() != null) out.add(new Fact("Temporary change ended", DAY.format(cc.getTemporaryEndedOn())
                    + ", " + outcome(cc) + ". " + cc.getTemporaryEndNote() + by(cc.getTemporaryEndedBy())));
            if (cc.getEffectivenessNeeded() != null) out.add(new Fact(cc.getEffectivenessNeeded() ? "Effectiveness check planned" : "No effectiveness check needed",
                    (cc.getEffectivenessDue() == null ? "" : "For " + DAY.format(cc.getEffectivenessDue()) + ". ") + cc.getEffectivenessPlanNote() + by(cc.getEffectivenessPlanBy())));
            if (cc.getEffectivenessResult() != null) out.add(new Fact("Effectiveness checked", DAY.format(cc.getEffectivenessCheckedOn()) + ", " + found(cc) + ". "
                    + cc.getEffectivenessNote() + by(cc.getEffectivenessCheckedBy())));
            if (!blank(cc.getEffectivenessCapaNumber())) out.add(new Fact("CAPA because the change was not effective", cc.getEffectivenessCapaNumber()));
        }
        return out;
    }

    /** For the PDF: what is done, then what is still open. */
    @Transactional(readOnly = true)
    public List<Fact> lines(QmsRecordType type, Long id) {
        QmsRecord r = records.findByTypeAndId(type, id);
        List<Fact> out = new ArrayList<>(facts(r));
        openAt(r, r.getStatus()).forEach(d -> out.add(new Fact("Still to do", d.text() + (d.due() == null ? "" : ", by " + DAY.format(d.due())))));
        return out;
    }

    private static String outcome(ChangeControl cc) { return "PERMANENT".equals(cc.getTemporaryEndOutcome()) ? "made permanent" : "back to the earlier state"; }

    private static String found(ChangeControl cc) { return "EFFECTIVE".equals(cc.getEffectivenessResult()) ? "effective" : "not effective"; }

    private static String notice(java.time.LocalDateTime at, String note, String by) {
        return (at == null ? "Yes" : DAY.format(at)) + (blank(note) ? "" : ". " + note) + by(by);
    }

    private static String by(String name) { return blank(name) ? "" : " (" + name + ")"; }

    private static boolean reportOwed(MarketComplaint mc)    { return Boolean.TRUE.equals(mc.getReportableToAuthority()) && mc.getAuthorityReportDate() == null; }
    private static boolean customerOwed(ChangeControl cc)    { return Boolean.TRUE.equals(cc.getCustomerNotificationRequired()) && !Boolean.TRUE.equals(cc.getCustomerNotificationSent()); }
    private static boolean regulatoryOwed(ChangeControl cc)  { return Boolean.TRUE.equals(cc.getRegulatoryNotificationRequired()) && !Boolean.TRUE.equals(cc.getRegulatoryNotificationSent()); }
    private static boolean temporaryRuns(ChangeControl cc)   { return "Temporary".equalsIgnoreCase(cc.getChangeCategory()) && cc.getTemporaryEndedOn() == null; }

    private static String customerText(ChangeControl cc) {
        return "Notify the customer of this change" + (blank(cc.getCustomerNotificationEmail()) ? "" : " (" + cc.getCustomerNotificationEmail() + ")");
    }
    private static String regulatoryText(ChangeControl cc) {
        return "Notify the authority of this change" + (blank(cc.getRegulatoryNotificationAuthority()) ? "" : " (" + cc.getRegulatoryNotificationAuthority() + ")");
    }
    private static boolean blank(String s) { return s == null || s.isBlank(); }
}
