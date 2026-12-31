package com.qms.module.lms.service;

import com.qms.common.exception.AppException;
import com.qms.module.lms.entity.TrainingSession;
import com.qms.module.lms.repository.TrainingSessionRepository;
import lombok.Builder;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Phase 4 Stage 8B (TM-30) — monthly training calendar.
 *
 * Returns {@link TrainingSession}s inside a calendar window, grouped
 * by day so the dashboard can render a month grid without a client-side
 * group-by pass. CANCELLED sessions are excluded.
 *
 * Window inputs are validated so the endpoint can only fetch one month
 * at a time — this keeps the response bounded no matter how many
 * sessions exist across the lifetime of the installation.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TrainingCalendarService {

    private final TrainingSessionRepository sessionRepository;

    @Data @Builder
    public static class CalendarEntry {
        private Long    sessionId;
        private Long    programId;
        private String  programCode;
        private String  programTitle;
        private String  sessionDate;    // ISO yyyy-MM-dd
        private String  sessionEndDate; // ISO; null for single-day
        private String  startTime;      // HH:mm or null
        private String  endTime;        // HH:mm or null
        private String  venue;
        private String  trainerName;
        private String  status;
    }

    @Data @Builder
    public static class MonthResponse {
        private int     year;
        private int     month;
        private int     totalSessions;
        private Map<String, List<CalendarEntry>> byDate; // key = ISO date
    }

    public MonthResponse month(int year, int month) {
        if (month < 1 || month > 12) {
            throw AppException.badRequest("Month must be 1..12 (received " + month + ").");
        }
        if (year < 2000 || year > 2100) {
            throw AppException.badRequest("Year out of range (received " + year + ").");
        }
        YearMonth ym = YearMonth.of(year, month);
        LocalDate first = ym.atDay(1);
        LocalDate last  = ym.atEndOfMonth();

        List<TrainingSession> rows = sessionRepository.findInWindow(first, last);

        Map<String, List<CalendarEntry>> byDate = new LinkedHashMap<>();
        for (TrainingSession s : rows) {
            CalendarEntry e = CalendarEntry.builder()
                    .sessionId(s.getId())
                    .programId(s.getProgram() != null ? s.getProgram().getId() : null)
                    .programCode(s.getProgram() != null ? s.getProgram().getCode() : null)
                    .programTitle(s.getProgram() != null ? s.getProgram().getTitle() : null)
                    .sessionDate(s.getSessionDate() != null ? s.getSessionDate().toString() : null)
                    .sessionEndDate(s.getSessionEndDate() != null ? s.getSessionEndDate().toString() : null)
                    .startTime(s.getStartTime() != null ? s.getStartTime().toString() : null)
                    .endTime(s.getEndTime() != null ? s.getEndTime().toString() : null)
                    .venue(s.getVenue() == null || s.getVenue().isBlank() ? (s.getClassroom() == null ? null : s.getClassroom().getName()) : s.getVenue())
                    .trainerName(s.getTrainerName())
                    .status(s.getStatus() != null ? s.getStatus().name() : null)
                    .build();
            byDate.computeIfAbsent(e.getSessionDate(), k -> new ArrayList<>()).add(e);
        }

        return MonthResponse.builder()
                .year(year)
                .month(month)
                .totalSessions(rows.size())
                .byDate(byDate)
                .build();
    }
}
