package com.qms.module.qmsaudit.service;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.common.exception.AppException;
import com.qms.common.util.CodeWords;
import com.qms.common.util.FactsPdf;
import com.qms.common.util.ZoneIds;
import com.qms.module.admin.pdftemplate.service.PdfTemplateService;
import com.qms.module.audit.annotation.Audited;
import com.qms.module.audit.context.AuditContext;
import com.qms.module.audit.context.AuditContextHolder;
import com.qms.module.audit.service.SignedActions;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.register.QualityFiles;
import com.qms.module.qmsaudit.entity.AuditCheck;
import com.qms.module.qmsaudit.entity.AuditFinding;
import com.qms.module.qmsaudit.entity.AuditSchedule;
import com.qms.module.qmsaudit.enums.AuditScheduleStatus;
import com.qms.module.qmsaudit.repository.AuditCheckRepository;
import com.qms.module.qmsaudit.repository.AuditFindingRepository;
import com.qms.module.qmsaudit.repository.AuditScheduleRepository;
import com.qms.module.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

/** The working papers of an audit: its checklist, its files and the printed report. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AuditWorkService {

    private static final int MAX_QUESTIONS = 300;

    private final AuditCheckRepository    checks;
    private final AuditFindingRepository  findings;
    private final AuditScheduleRepository audits;
    private final QualityFiles            files;
    private final SignedActions           signed;
    private final OrgSecurityService      org;
    private final PdfTemplateService      design;

    public record Question(String question, String reference) {}

    /** Questions to add, and/or an earlier audit whose questions are taken over. */
    public record NewQuestions(List<Question> questions, Long fromAuditId) {}

    public record Answer(AuditCheck.Answer answer, String remark) {}

    // ── Checklist ──

    public List<AuditCheck> checklist(Long auditId) {
        audit(auditId);
        return checks.findAllByAuditIdOrderById(auditId);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS_AUDIT, entityType = "AuditSchedule", entityIdArgIndex = 0, description = "Checklist questions added")
    @Transactional
    public List<AuditCheck> add(Long auditId, NewQuestions in) {
        requireOpen(audit(auditId));
        List<Question> wanted = new ArrayList<>(in.questions() == null ? List.of() : in.questions());
        if (in.fromAuditId() != null) {
            audit(in.fromAuditId());
            for (AuditCheck c : checks.findAllByAuditIdOrderById(in.fromAuditId())) if (c.getRemovedAt() == null) wanted.add(new Question(c.getQuestion(), c.getReference()));
        }
        List<AuditCheck> now = checks.findAllByAuditIdOrderById(auditId);
        Set<String> there = new HashSet<>();
        for (AuditCheck c : now) if (c.getRemovedAt() == null) there.add(c.getQuestion().toLowerCase());
        List<AuditCheck> added = new ArrayList<>();
        for (Question q : wanted) {
            String text = q.question() == null ? "" : q.question().trim(), ref = q.reference() == null || q.reference().isBlank() ? null : q.reference().trim();
            if (text.isEmpty() || !there.add(text.toLowerCase())) continue;
            if (text.length() > 1000) throw AppException.badRequest("A question can have 1000 characters at most.");
            if (ref != null && ref.length() > 200) throw AppException.badRequest("A reference can have 200 characters at most.");
            added.add(AuditCheck.builder().auditId(auditId).question(text).reference(ref).build());
        }
        if (added.isEmpty()) throw AppException.badRequest("There is no new question to add.");
        if (there.size() > MAX_QUESTIONS) throw AppException.badRequest("A checklist can have " + MAX_QUESTIONS + " questions at most.");
        checks.saveAll(added);
        says(added.size() == 1 ? "Checklist question added: " + added.get(0).getQuestion() : added.size() + " checklist questions added");
        return checks.findAllByAuditIdOrderById(auditId);
    }

    @Audited(action = AuditAction.UPDATE, module = AuditModule.QMS_AUDIT, entityType = "AuditCheck", entityIdArgIndex = 0, description = "Checklist question answered")
    @Transactional
    public AuditCheck answer(Long id, Answer in) {
        AuditCheck c = check(id);
        AuditSchedule a = audit(c.getAuditId());
        requireOpen(a);
        if (a.getStatus() == AuditScheduleStatus.PLANNED) throw AppException.badRequest("Start the audit before you answer the checklist.");
        if (in.answer() == null) throw AppException.badRequest("Choose an answer.");
        String remark = in.remark() == null || in.remark().isBlank() ? null : in.remark().trim();
        if (in.answer() == AuditCheck.Answer.NO && remark == null) throw AppException.badRequest("Write down what you saw when the answer is No.");
        String before = c.getAnswer() == null ? null : word(c.getAnswer());
        c.setAnswer(in.answer());
        c.setRemark(remark);
        c.setAnsweredByName(me());
        c.setAnsweredAt(ZoneIds.nowApp());
        says((before == null ? "Checklist answer " : "Checklist answer changed from " + before + " to ") + word(in.answer()) + " of " + a.getRecordNumber() + ": " + c.getQuestion());
        return checks.save(c);
    }

    @Audited(action = AuditAction.VOID, module = AuditModule.QMS_AUDIT, entityType = "AuditCheck", entityIdArgIndex = 0, description = "Checklist question taken off")
    @Transactional
    public AuditCheck takeOff(Long id, String reason) {
        AuditCheck c = check(id);
        requireOpen(audit(c.getAuditId()));
        if (reason == null || reason.isBlank()) throw AppException.badRequest("Say why the question is taken off.");
        if (reason.trim().length() > 500) throw AppException.badRequest("The reason can have 500 characters at most.");
        c.setRemovedReason(reason.trim());
        c.setRemovedByName(me());
        c.setRemovedAt(ZoneIds.nowApp());
        return checks.save(c);
    }

    /** An audit is done when its checklist is. */
    void requireAnswered(Long auditId) {
        long left = checks.countByAuditIdAndRemovedAtIsNullAndAnswerIsNull(auditId);
        if (left > 0) throw AppException.badRequest(left == 1 ? "1 checklist question has no answer yet." : left + " checklist questions have no answer yet.");
    }

    // ── Files ──

    public List<Map<String, Object>> files(Long auditId) { audit(auditId); return files.list(QualityFiles.AUDIT, auditId); }

    @Audited(action = AuditAction.UPLOAD, module = AuditModule.QMS_AUDIT, entityType = "AuditSchedule", entityIdArgIndex = 0, description = "File added to an audit")
    @Transactional
    public Map<String, Object> addFile(Long auditId, MultipartFile file) {
        if (audit(auditId).getStatus() == AuditScheduleStatus.CANCELLED) throw AppException.badRequest("This audit was cancelled.");
        String name = files.add(QualityFiles.AUDIT, auditId, file);
        says("File added: " + name);
        return Map.of("fileName", name);
    }

    public QualityFiles.Download file(Long auditId, Long fileId) { audit(auditId); return files.read(QualityFiles.AUDIT, auditId, fileId); }

    // ── Report ──

    public QualityFiles.Download pdf(Long auditId) {
        AuditSchedule a = audit(auditId);
        List<String[]> facts = new ArrayList<>();
        fact(facts, "Status", CodeWords.of(a.getStatus()));
        fact(facts, "Type", CodeWords.of(a.getAuditType()));
        fact(facts, "Scope", a.getScope());
        fact(facts, "Lead auditor", a.getLeadAuditorName());
        fact(facts, "Planned for", FactsPdf.text(a.getScheduledDate()));
        fact(facts, "Completed on", FactsPdf.text(a.getCompletedDate()));
        List<AuditFinding> found = findings.findAllByAuditIdOrderByFindingNo(auditId);
        fact(facts, "Findings", found.isEmpty() ? a.getFindings() : String.valueOf(found.stream().filter(f -> f.getStatus() != AuditFinding.Status.VOID).count()));
        fact(facts, "Observations", a.getObservations());

        Map<String, List<Map<String, Object>>> parts = new LinkedHashMap<>();
        List<Map<String, Object>> list = new ArrayList<>();
        List<AuditCheck> all = checks.findAllByAuditIdOrderById(auditId);
        for (AuditCheck c : all) {
            if (c.getRemovedAt() != null) continue;
            list.add(row("No.", list.size() + 1, "Question", c.getQuestion(), "Reference", c.getReference(), "Answer", c.getAnswer() == null ? "Open" : word(c.getAnswer()),
                    "Remark", c.getRemark(), "By", c.getAnsweredByName() == null ? null : c.getAnsweredByName() + ", " + FactsPdf.text(c.getAnsweredAt())));
        }
        parts.put("Checklist", list);
        List<Map<String, Object>> f = new ArrayList<>();
        for (AuditFinding x : found) f.add(row("No.", x.getFindingNo(), "Seriousness", CodeWords.of(x.getSeverity()), "Finding", x.getText(), "Owner", x.getOwnerName(), "Due", x.getDueDate(),
                "State", switch (x.getStatus()) { case OPEN -> "Open"; case CLOSED -> "Closed"; case VOID -> "Withdrawn"; }, "What was done", x.getOutcome(), "CAPA", x.getCapaNumber()));
        parts.put("Findings", f);
        List<Map<String, Object>> papers = new ArrayList<>();
        for (Map<String, Object> x : files.list(QualityFiles.AUDIT, auditId)) papers.add(row("File", x.get("fileName"), "Added by", x.get("uploadedBy"), "On", x.get("uploadedAt")));
        parts.put("Files", papers);

        List<Map<String, Object>> signatures = new ArrayList<>(signed.of(AuditModule.QMS_AUDIT, "AuditSchedule", List.of(auditId)));
        signatures.addAll(signed.of(AuditModule.QMS_AUDIT, "AuditFinding", found.stream().map(AuditFinding::getId).toList()));
        signatures.addAll(signed.of(AuditModule.QMS_AUDIT, "AuditCheck", all.stream().map(AuditCheck::getId).toList()));
        signatures.sort(Comparator.comparing(m -> (Date) m.get("Date and time")));
        parts.put("Electronic signatures", signatures);
        return new QualityFiles.Download(a.getRecordNumber() + ".pdf", FactsPdf.of(design.companyName(), design.sharedLogoImage(), "Audit report", a.getRecordNumber(), a.getTitle(),
                facts, parts, me()));
    }

    // ── Helpers ──

    private static void fact(List<String[]> facts, String label, String value) { if (value != null && !value.isBlank()) facts.add(new String[]{label, value}); }

    private static Map<String, Object> row(Object... labelThenValue) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < labelThenValue.length; i += 2) m.put((String) labelThenValue[i], labelThenValue[i + 1]);
        return m;
    }

    private static String word(AuditCheck.Answer a) { return switch (a) { case YES -> "Yes"; case NO -> "No"; case NOT_APPLICABLE -> "Not applicable"; }; }

    private static void says(String what) { AuditContextHolder.set(AuditContext.builder().description(what).build()); }

    private static void requireOpen(AuditSchedule a) {
        if (a.getStatus() == AuditScheduleStatus.COMPLETED) throw AppException.badRequest("This audit is completed, so its checklist stays as it is.");
        if (a.getStatus() == AuditScheduleStatus.CANCELLED) throw AppException.badRequest("This audit was cancelled.");
    }

    private AuditCheck check(Long id) {
        return checks.findById(id).filter(c -> c.getRemovedAt() == null).orElseThrow(() -> AppException.notFound("Checklist question", id));
    }

    private AuditSchedule audit(Long id) { return audits.findById(id).orElseThrow(() -> AppException.notFound("Audit Schedule", id)); }

    private String me() { return org.currentUser().map(User::getFullName).orElse("SYSTEM"); }
}
