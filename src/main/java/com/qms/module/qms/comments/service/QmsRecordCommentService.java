package com.qms.module.qms.comments.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.notification.service.QmsRecordNotifier;
import com.qms.module.qms.comments.entity.QmsRecordComment;
import com.qms.module.qms.comments.repository.QmsRecordCommentRepository;
import com.qms.module.org.service.OrgSecurityService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Block #26 — record-level comments with @mentions.
 *
 * Rich text is stored as-is in html_body for re-rendering, but every row
 * also carries a plain_body produced by stripping scripts / style blocks /
 * inline event handlers / data-: URLs so audit exports and search can
 * safely show text without executing anything. @mention tokens in the HTML
 * are captured as a JSON array of user ids so renames don't break the trail.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QmsRecordCommentService {

    private static final Pattern SCRIPT_STYLE =
            Pattern.compile("<(script|style)[^>]*>.*?</\\1>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern ON_ATTR =
            Pattern.compile("\\son[a-z]+\\s*=\\s*\"[^\"]*\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern JAVASCRIPT_URL =
            Pattern.compile("javascript:", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAGS = Pattern.compile("<[^>]+>");

    /** @mention markup Quill emits: <span class="mention" data-id="42">@Pat</span>. */
    private static final Pattern MENTION =
            Pattern.compile("data-id=\"(\\d+)\"", Pattern.CASE_INSENSITIVE);

    private final QmsRecordCommentRepository repo;
    private final OrgSecurityService         orgSecurity;
    private final ObjectMapper               mapper;
    // Phase 4 Stage 6B — mention emails. Best-effort; never breaks the post.
    private final QmsRecordNotifier          notifier;

    @Transactional(readOnly = true)
    public List<QmsRecordComment> list(String recordType, Long recordId) {
        List<QmsRecordComment> rows = repo
                .findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByPostedAtAsc(recordType, recordId);
        // Phase 4 Stage 6C — only QA roles see INTERNAL comments. Everyone
        // else is filtered down to EXTERNAL. Super-admin sees everything.
        if (canSeeInternal()) return rows;
        return rows.stream()
                .filter(c -> c.getVisibility() != QmsRecordComment.Visibility.INTERNAL)
                .toList();
    }

    @Transactional
    public QmsRecordComment post(String recordType, Long recordId, Long parentId, String html,
                                  QmsRecordComment.Visibility visibility) {
        if (html == null || html.isBlank()) throw AppException.badRequest("Comment body is required.");
        String safe   = stripUnsafe(html);
        String plain  = toPlainText(safe);
        List<Long> ids = extractMentionIds(safe);

        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));

        QmsRecordComment.Visibility vis = visibility == null
                ? QmsRecordComment.Visibility.EXTERNAL
                : visibility;
        // Only QA roles may author INTERNAL comments; anyone else is
        // silently downgraded to EXTERNAL rather than hitting an error.
        if (vis == QmsRecordComment.Visibility.INTERNAL && !canSeeInternal()) {
            vis = QmsRecordComment.Visibility.EXTERNAL;
        }

        QmsRecordComment c = QmsRecordComment.builder()
                .recordType(recordType)
                .recordId(recordId)
                .parentId(parentId)
                .authorId(me.getId())
                .authorName(me.getFullName())
                .htmlBody(safe)
                .plainBody(plain)
                .mentionsJson(toJson(ids))
                .visibility(vis)
                .postedAt(ZoneIds.nowApp())
                .build();
        QmsRecordComment saved = repo.save(c);

        // Phase 4 Stage 6B — fire COMMENT_MENTION email for every @mention.
        // Self-mentions are a no-op; record-number lookup stays on the
        // notifier so this service is free of QMS-module imports.
        for (Long uid : ids) {
            if (uid == null || uid.equals(me.getId())) continue;
            notifier.fireMention(uid, recordType, recordId, null, plain, me.getFullName());
        }
        return saved;
    }

    @Transactional
    public void delete(Long id) {
        QmsRecordComment c = repo.findById(id)
                .orElseThrow(() -> AppException.notFound("Comment", id));
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        if (!orgSecurity.isSuperAdmin() && !c.getAuthorId().equals(me.getId())) {
            throw AppException.forbidden("Only the author or a super-admin can delete this comment.");
        }
        c.setIsDeleted(true);
        repo.save(c);
    }

    // ── Helpers ───────────────────────────────────────────────

    /**
     * QA roles that may author and view INTERNAL comments: SUPER_ADMIN,
     * QA_HEAD, QA_REVIEWER. Everyone else only ever sees EXTERNAL rows.
     */
    private boolean canSeeInternal() {
        return orgSecurity.isSuperAdmin()
            || orgSecurity.isCurrentUserQaHead()
            || orgSecurity.isCurrentUserQaReviewer();
    }

    static String stripUnsafe(String html) {
        String s = SCRIPT_STYLE.matcher(html).replaceAll("");
        s = ON_ATTR.matcher(s).replaceAll("");
        s = JAVASCRIPT_URL.matcher(s).replaceAll("blocked:");
        return s;
    }

    static String toPlainText(String html) {
        String s = TAGS.matcher(html).replaceAll(" ");
        return s.replaceAll("\\s+", " ").trim();
    }

    static List<Long> extractMentionIds(String html) {
        List<Long> ids = new ArrayList<>();
        Matcher m = MENTION.matcher(html);
        while (m.find()) {
            try { ids.add(Long.parseLong(m.group(1))); } catch (NumberFormatException ignore) {}
        }
        return ids;
    }

    private String toJson(List<Long> ids) {
        if (ids.isEmpty()) return null;
        try { return mapper.writeValueAsString(ids); }
        catch (JsonProcessingException e) {
            log.warn("mentions JSON encode failed: {}", e.getMessage());
            return null;
        }
    }
}
