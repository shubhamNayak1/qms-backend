package com.qms.module.qms.common.access;

import com.qms.common.enums.QmsRecordType;
import com.qms.module.qms.common.service.QmsRecordLookupService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Every address under one QMS record needs the right to view that record, and
 * its PDF the right to print. Checked here once, so no endpoint can forget it.
 */
@Component
@RequiredArgsConstructor
public class QmsRecordViewInterceptor implements HandlerInterceptor {

    private static final Pattern RECORD =
            Pattern.compile("/api/v1/(?:qms|audit/record)/([A-Za-z_-]+)/(\\d+)(/.*)?");

    private final QmsAccess access;
    private final QmsRecordLookupService records;

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
        Matcher m = RECORD.matcher(req.getServletPath());
        if (!m.matches()) return true;
        QmsRecordType type = QmsAccess.typeOf(m.group(1));
        if (type == null) return true;
        access.requireView(records.findByTypeAndId(type, Long.valueOf(m.group(2))));
        if ("/report.pdf".equals(m.group(3)) && !access.me().systemAccount()) access.require(type, QmsAction.PRINT_REPORT);
        return true;
    }
}
