package com.qms.module.reports.subscription.service;

import com.qms.common.product.Product;
import com.qms.common.product.Products;
import com.qms.common.exception.AppException;
import com.qms.common.util.ZoneIds;
import com.qms.module.notification.service.EmailNotificationService;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.common.export.QmsReportExportService;
import com.qms.module.reports.custom.service.CustomReportService;
import com.qms.module.reports.mgmtreview.entity.ManagementReview;
import com.qms.module.reports.mgmtreview.service.ManagementReviewService;
import com.qms.module.reports.subscription.entity.ReportSubscription;
import com.qms.module.reports.subscription.entity.ReportSubscriptionRun;
import com.qms.module.reports.subscription.repository.ReportSubscriptionRepository;
import com.qms.module.reports.subscription.repository.ReportSubscriptionRunRepository;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/**
 * Phase 4 Stage 10D — Report subscriptions service.
 *
 * Users subscribe to a report (QMS log, QMS summary, Management Review)
 * + cadence; the scheduler runs each day at 08:00 Asia/Kolkata, picks
 * subscriptions whose next_due_at has arrived, generates the report
 * payload, writes a run row, and emails the user a download link.
 *
 * Idempotency: each run has its own row, so a container restart or a
 * second scheduler fire for the same day creates (at most) one extra
 * run — which the user can delete. The next_due_at is advanced inside
 * the same transaction so a retried pick-up skips the row.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportSubscriptionService {

    private final ReportSubscriptionRepository     subs;
    private final ReportSubscriptionRunRepository  runs;
    private final UserRepository                   users;
    private final OrgSecurityService               orgSecurity;
    private final QmsReportExportService           qmsExport;
    private final ManagementReviewService          mgmtReview;
    private final CustomReportService              customReports;
    private final EmailNotificationService         emails;
    private final Products                         products;

    @Value("${qms.email.base-url:https://qms.baserastech.com}")
    private String baseUrl;

    // ── CRUD ──

    @Transactional(readOnly = true)
    public List<ReportSubscription> listMine() {
        Long me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required.")).getId();
        return subs.findAllByUserIdAndIsDeletedFalseOrderByIdDesc(me).stream().filter(this::isHere).toList();
    }

    @Transactional(readOnly = true)
    public ReportSubscription get(Long id) {
        ReportSubscription row = subs.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> AppException.notFound("ReportSubscription", id));
        ensureOwnerOrAdmin(row);
        return row;
    }

    @Transactional
    public ReportSubscription save(ReportSubscription req) {
        if (req.getCadence() == null) throw AppException.badRequest("Choose how often the report is sent.");
        Long me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required.")).getId();
        ReportSubscription row = req.getId() == null ? new ReportSubscription()
                : subs.findByIdAndIsDeletedFalse(req.getId())
                        .orElseThrow(() -> AppException.notFound("ReportSubscription", req.getId()));

        if (row.getId() != null) ensureOwnerOrAdmin(row);

        // Fresh row is owned by the current user. An admin edit cannot
        // reassign to someone else — avoid the "subscribe other people
        // to your report" footgun.
        if (row.getUserId() == null) row.setUserId(me);

        row.setName(trim(req.getName(), "Subscription"));
        row.setEnabled(req.getEnabled() == null ? Boolean.TRUE : req.getEnabled());
        row.setReportKind(req.getReportKind());
        row.setRecordType(req.getRecordType());
        row.setFormat(req.getFormat() == null ? ReportSubscription.Format.PDF : req.getFormat());
        row.setCadence(req.getCadence());
        row.setDayOfWeek(req.getDayOfWeek());
        row.setDayOfMonth(req.getDayOfMonth());
        row.setWindowDays(req.getWindowDays());
        row.setSavedReportId(req.getSavedReportId());
        row.setNextDueAt(computeNextDue(row, LocalDateTime.now(ZoneIds.app())));

        validate(row);
        if (!isHere(row)) throw Products.missing(Product.QMS);
        return subs.save(row);
    }

    @Transactional(readOnly = true)
    public List<ReportSubscriptionRun> listRuns(Long subscriptionId) {
        ReportSubscription sub = get(subscriptionId);
        return runs.findTop20BySubscriptionIdAndIsDeletedFalseOrderByGeneratedAtDesc(sub.getId());
    }

    @Transactional(readOnly = true)
    public ReportSubscriptionRun downloadRun(Long runId) {
        ReportSubscriptionRun run = runs.findByIdAndIsDeletedFalse(runId)
                .orElseThrow(() -> AppException.notFound("ReportSubscriptionRun", runId));
        ReportSubscription sub = subs.findByIdAndIsDeletedFalse(run.getSubscriptionId())
                .orElseThrow(() -> AppException.notFound("ReportSubscription", run.getSubscriptionId()));
        ensureOwnerOrAdmin(sub);
        if (run.getBody() == null || run.getBody().length == 0) {
            throw AppException.notFound("ReportSubscriptionRun(body)", runId);
        }
        return run;
    }

    /** Whether the report is about a product this installation has. A saved report checks that itself when it runs. */
    private boolean isHere(ReportSubscription sub) {
        return sub.getReportKind() == ReportSubscription.ReportKind.SAVED_REPORT
                ? customReports.isHere(sub.getSavedReportId()) : products.isOn(Product.QMS);
    }

    // ── Scheduler entry point ──

    /**
     * Picks all due subscriptions at the given reference time and runs
     * them one-by-one in their own transaction so one bad subscription
     * doesn't block the rest of the batch.
     */
    public int runDue(LocalDateTime at) {
        List<ReportSubscription> due = subs.findAllByEnabledTrueAndIsDeletedFalseAndNextDueAtLessThanEqual(at);
        int ok = 0;
        for (ReportSubscription sub : due) {
            if (!isHere(sub)) continue;   // waits until its product is switched on again
            try {
                runOne(sub.getId(), at);
                ok++;
            } catch (Exception ex) {
                log.warn("Report subscription {} run failed: {}", sub.getId(), ex.getMessage());
            }
        }
        return ok;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void runOne(Long subscriptionId, LocalDateTime at) {
        ReportSubscription sub = subs.findByIdAndIsDeletedFalse(subscriptionId)
                .orElseThrow(() -> AppException.notFound("ReportSubscription", subscriptionId));

        // Advance next_due_at inside this txn so a concurrent scheduler
        // doesn't double-trigger. Even if the generation below fails,
        // the run row records the error and the cadence moves forward —
        // retries are an explicit "Run now" click.
        sub.setLastRunAt(at);
        sub.setNextDueAt(computeNextDue(sub, at.plusMinutes(1)));
        subs.save(sub);

        byte[] payload;
        String mime;
        String filename;
        try {
            Generated g = generate(sub);
            payload  = g.bytes;
            mime     = g.mime;
            filename = g.filename;
        } catch (Exception ex) {
            writeRun(sub, at, ReportSubscriptionRun.Status.FAILED, null, null, null, ex.getMessage());
            throw ex;
        }

        ReportSubscriptionRun run = writeRun(sub, at,
                ReportSubscriptionRun.Status.GENERATED, payload, mime, filename, null);

        // Email delivery is best-effort — if it fails the run row stays
        // as GENERATED and the user can still pick it up from the list.
        try {
            User recipient = users.findByIdAndIsDeletedFalse(sub.getUserId()).orElse(null);
            if (recipient != null && recipient.getEmail() != null && !recipient.getEmail().isBlank()) {
                String downloadUrl = baseUrl + "/settings/report-subscriptions?run=" + run.getId();
                emails.notifyUser("REPORT_SUBSCRIPTION_READY", recipient, Map.of(
                        "subscriptionName", sub.getName(),
                        "reportKind",       sub.getReportKind().name(),
                        "generatedAt",      at.toString(),
                        "downloadUrl",      downloadUrl,
                        "filename",         filename
                ));
                run.setStatus(ReportSubscriptionRun.Status.EMAILED);
                runs.save(run);
            }
        } catch (Exception ex) {
            log.warn("Report subscription {} email failed: {}", sub.getId(), ex.getMessage());
            // Leave status as GENERATED so the user can still download.
        }
    }

    // ── Generation strategies ──

    private record Generated(byte[] bytes, String mime, String filename) {}

    private Generated generate(ReportSubscription sub) {
        switch (sub.getReportKind()) {
            case QMS_LOG -> {
                if (sub.getRecordType() == null) throw AppException.badRequest("QMS_LOG needs recordType.");
                int days = sub.getWindowDays() == null ? defaultWindowDays(sub.getCadence()) : sub.getWindowDays();
                LocalDate to = LocalDate.now(ZoneIds.app());
                LocalDate from = to.minusDays(days);
                QmsReportExportService.Format fmt = toExportFormat(sub.getFormat());
                byte[] body = qmsExport.exportLog(sub.getRecordType(), from, to, fmt);
                return new Generated(body, mimeFor(sub.getFormat()),
                        qmsExport.filename(sub.getRecordType(), QmsReportExportService.Report.LOG, fmt));
            }
            case QMS_SUMMARY -> {
                if (sub.getRecordType() == null) throw AppException.badRequest("QMS_SUMMARY needs recordType.");
                QmsReportExportService.Format fmt = toExportFormat(sub.getFormat());
                byte[] body = qmsExport.exportSummary(sub.getRecordType(), fmt);
                return new Generated(body, mimeFor(sub.getFormat()),
                        qmsExport.filename(sub.getRecordType(), QmsReportExportService.Report.SUMMARY, fmt));
            }
            case MGMT_REVIEW -> {
                LocalDate[] w = ManagementReviewService.previousMonthWindow();
                ManagementReview row = mgmtReview.generate(w[0], w[1], ManagementReview.Kind.MONTHLY);
                byte[] body = mgmtReview.downloadPdf(row.getId());
                return new Generated(body, "application/pdf", row.getReportNumber() + ".pdf");
            }
            case SAVED_REPORT -> {
                if (sub.getSavedReportId() == null) {
                    throw AppException.badRequest("SAVED_REPORT needs a savedReportId.");
                }
                // CSV is lighter for scheduled delivery; XLSX if explicitly chosen.
                CustomReportService.Format fmt = sub.getFormat() == ReportSubscription.Format.XLSX
                        ? CustomReportService.Format.XLSX
                        : CustomReportService.Format.CSV;
                CustomReportService.Rendered r = customReports.run(sub.getSavedReportId(), fmt);
                return new Generated(r.bytes(), r.mime(), r.filename());
            }
            default -> throw AppException.badRequest("Unsupported reportKind " + sub.getReportKind());
        }
    }

    private static QmsReportExportService.Format toExportFormat(ReportSubscription.Format f) {
        return switch (f) {
            case PDF  -> QmsReportExportService.Format.PDF;
            case XLSX -> QmsReportExportService.Format.XLSX;
            case CSV  -> QmsReportExportService.Format.CSV;
        };
    }

    private static String mimeFor(ReportSubscription.Format f) {
        return switch (f) {
            case PDF  -> "application/pdf";
            case XLSX -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case CSV  -> "text/csv";
        };
    }

    private static int defaultWindowDays(ReportSubscription.Cadence c) {
        return switch (c) {
            case DAILY   -> 1;
            case WEEKLY  -> 7;
            case MONTHLY -> 31;
        };
    }

    private ReportSubscriptionRun writeRun(ReportSubscription sub, LocalDateTime at,
                                           ReportSubscriptionRun.Status status,
                                           byte[] payload, String mime, String filename,
                                           String err) {
        ReportSubscriptionRun run = ReportSubscriptionRun.builder()
                .subscriptionId(sub.getId())
                .generatedAt(at)
                .status(status)
                .errorMessage(err)
                .sizeBytes(payload == null ? null : payload.length)
                .mimeType(mime)
                .body(payload)
                .build();
        return runs.save(run);
    }

    // ── Cadence math ──

    /**
     * Compute the next due time at 08:00 Asia/Kolkata on the next
     * matching day. "from" is the pivot — supply "now" when editing,
     * and "last_run_at + 1 minute" after a successful run to prevent
     * same-day re-fire.
     */
    static LocalDateTime computeNextDue(ReportSubscription sub, LocalDateTime from) {
        LocalDate day = from.toLocalDate();
        LocalTime eight = LocalTime.of(8, 0);
        switch (sub.getCadence()) {
            case DAILY -> {
                LocalDate when = from.toLocalTime().isBefore(eight) ? day : day.plusDays(1);
                return LocalDateTime.of(when, eight);
            }
            case WEEKLY -> {
                int want = sub.getDayOfWeek() == null ? 1 : Math.max(1, Math.min(7, sub.getDayOfWeek()));
                LocalDate candidate = day;
                for (int i = 0; i < 14; i++) {
                    LocalDate c = day.plusDays(i);
                    if (c.getDayOfWeek() == DayOfWeek.of(want)) {
                        if (i == 0 && from.toLocalTime().isAfter(eight)) continue;
                        candidate = c;
                        return LocalDateTime.of(candidate, eight);
                    }
                }
                // fall-through safety — one week ahead on the requested day
                return LocalDateTime.of(day.plusWeeks(1), eight);
            }
            case MONTHLY -> {
                int want = sub.getDayOfMonth() == null ? 1 : Math.max(1, Math.min(28, sub.getDayOfMonth()));
                LocalDate thisMonth = day.withDayOfMonth(Math.min(want, day.lengthOfMonth()));
                if (!thisMonth.isBefore(day) && (thisMonth.isAfter(day) || from.toLocalTime().isBefore(eight))) {
                    return LocalDateTime.of(thisMonth, eight);
                }
                YearMonth nextYm = YearMonth.from(day).plusMonths(1);
                LocalDate next = nextYm.atDay(Math.min(want, nextYm.lengthOfMonth()));
                return LocalDateTime.of(next, eight);
            }
        }
        return from.plusDays(1).withHour(8).withMinute(0).withSecond(0).withNano(0);
    }

    // ── Guards ──

    private void validate(ReportSubscription row) {
        if (row.getReportKind() == null)   throw AppException.badRequest("reportKind is required.");
        if (row.getCadence() == null)      throw AppException.badRequest("cadence is required.");
        if ((row.getReportKind() == ReportSubscription.ReportKind.QMS_LOG
                || row.getReportKind() == ReportSubscription.ReportKind.QMS_SUMMARY)
                && (row.getRecordType() == null || row.getRecordType().isBlank())) {
            throw AppException.badRequest("recordType is required for QMS log/summary.");
        }
        // Mgmt review is monthly by definition; force MONTHLY cadence.
        if (row.getReportKind() == ReportSubscription.ReportKind.MGMT_REVIEW) {
            row.setCadence(ReportSubscription.Cadence.MONTHLY);
        }
        // Stage 11 — SAVED_REPORT needs a savedReportId pointer.
        if (row.getReportKind() == ReportSubscription.ReportKind.SAVED_REPORT
                && row.getSavedReportId() == null) {
            throw AppException.badRequest("savedReportId is required for SAVED_REPORT subscriptions.");
        }
    }

    private void ensureOwnerOrAdmin(ReportSubscription row) {
        var me = orgSecurity.currentUser()
                .orElseThrow(() -> AppException.forbidden("Authentication required."));
        if (!row.getUserId().equals(me.getId())
                && !orgSecurity.isSuperAdmin()) {
            throw AppException.forbidden("Not your subscription.");
        }
    }

    private static String trim(String s, String fallback) {
        if (s == null) return fallback;
        String t = s.trim();
        return t.isEmpty() ? fallback : t;
    }
}
