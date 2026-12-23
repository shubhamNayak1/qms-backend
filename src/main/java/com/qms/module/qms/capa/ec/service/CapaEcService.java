package com.qms.module.qms.capa.ec.service;

import com.qms.common.exception.AppException;
import com.qms.common.util.HtmlSanitizer;
import com.qms.module.qms.capa.ec.dto.CapaEcAnswerRequest;
import com.qms.module.qms.capa.ec.dto.CapaEcAnswerResponse;
import com.qms.module.qms.capa.ec.entity.CapaEcAnswer;
import com.qms.module.qms.capa.ec.entity.CapaEcQuestion;
import com.qms.module.qms.capa.ec.repository.CapaEcAnswerRepository;
import com.qms.module.qms.capa.ec.repository.CapaEcQuestionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Phase 4 Stage 7F — EC 12-point questionnaire read + upsert.
 *
 * Questions come from the seeded master (V90). Answers are upserted
 * per (assessment, question) so re-saving the form overwrites the
 * row rather than creating a duplicate. Read side joins answers to
 * the question master so the UI gets question text + order without a
 * second round-trip.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CapaEcService {

    private final CapaEcQuestionRepository questionRepo;
    private final com.qms.module.qms.common.access.QmsAccess access;
    private final CapaEcAnswerRepository   answerRepo;

    /** Admin-side list — active questions in display order. */
    public List<CapaEcQuestion> questions() {
        return questionRepo.findAllByActiveTrueOrderBySortOrderAsc();
    }

    /**
     * Full answer set for an assessment cycle, decorated with question
     * text. Missing questions still appear (answer=null) so the UI can
     * render the whole 12-row form from one response.
     */
    public List<CapaEcAnswerResponse> answers(Long assessmentId) {
        Map<String, CapaEcAnswer> byCode = new HashMap<>();
        for (CapaEcAnswer a : answerRepo.findAllByAssessmentIdOrderByQuestionCodeAsc(assessmentId)) {
            byCode.put(a.getQuestionCode(), a);
        }
        return questionRepo.findAllByActiveTrueOrderBySortOrderAsc().stream()
                .map(q -> decorate(assessmentId, q, byCode.get(q.getCode())))
                .toList();
    }

    @Transactional
    public CapaEcAnswerResponse upsert(Long assessmentId, CapaEcAnswerRequest req) {
        access.require(com.qms.common.enums.QmsRecordType.CAPA, com.qms.module.qms.common.access.QmsAction.QA_EFFECTIVENESS_REVIEW);
        if (req.getQuestionCode() == null || req.getQuestionCode().isBlank()) {
            throw AppException.badRequest("questionCode is required");
        }
        CapaEcQuestion q = questionRepo.findById(req.getQuestionCode())
                .orElseThrow(() -> AppException.badRequest(
                        "Unknown EC question code: " + req.getQuestionCode()));
        String ans = req.getAnswer() == null ? null : req.getAnswer().trim().toUpperCase();
        if (ans != null && !Set.of("YES", "NO", "N_A").contains(ans)) {
            throw AppException.badRequest("answer must be YES, NO or N_A — got '" + req.getAnswer() + "'");
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String username = (auth != null && auth.isAuthenticated()) ? auth.getName() : "SYSTEM";

        CapaEcAnswer a = answerRepo
                .findByAssessmentIdAndQuestionCode(assessmentId, req.getQuestionCode())
                .orElseGet(() -> CapaEcAnswer.builder()
                        .assessmentId(assessmentId)
                        .questionCode(req.getQuestionCode())
                        .build());
        a.setAnswer(ans);
        a.setRemark(req.getRemark() == null ? null : HtmlSanitizer.sanitize(req.getRemark()));
        a.setAnsweredByName(username);
        a.setAnsweredAt(LocalDateTime.now());

        CapaEcAnswer saved = answerRepo.save(a);
        return decorate(assessmentId, q, saved);
    }

    /**
     * True when every active question has a non-null YES/NO/N_A answer
     * for the given assessment cycle. Used by callers (e.g. the EC
     * review service) to gate "accept this cycle" on a complete form.
     */
    public boolean isComplete(Long assessmentId) {
        Set<String> activeCodes = new LinkedHashSet<>();
        for (CapaEcQuestion q : questionRepo.findAllByActiveTrueOrderBySortOrderAsc()) {
            activeCodes.add(q.getCode());
        }
        for (CapaEcAnswer a : answerRepo.findAllByAssessmentIdOrderByQuestionCodeAsc(assessmentId)) {
            if (a.getAnswer() != null && !a.getAnswer().isBlank()) {
                activeCodes.remove(a.getQuestionCode());
            }
        }
        return activeCodes.isEmpty();
    }

    private CapaEcAnswerResponse decorate(Long assessmentId, CapaEcQuestion q, CapaEcAnswer a) {
        CapaEcAnswerResponse r = new CapaEcAnswerResponse();
        r.setAssessmentId(assessmentId);
        r.setQuestionCode(q.getCode());
        r.setQuestionSortOrder(q.getSortOrder());
        r.setQuestionText(q.getQuestion());
        if (a != null) {
            r.setId(a.getId());
            r.setAnswer(a.getAnswer());
            r.setRemark(a.getRemark());
            r.setAnsweredById(a.getAnsweredById());
            r.setAnsweredByName(a.getAnsweredByName());
            r.setAnsweredAt(a.getAnsweredAt());
        }
        return r;
    }
}
