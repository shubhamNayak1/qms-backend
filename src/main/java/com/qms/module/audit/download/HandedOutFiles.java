package com.qms.module.audit.download;

import com.qms.common.enums.AuditAction;
import com.qms.common.enums.AuditModule;
import com.qms.module.audit.service.AuditLogService;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.common.enums.QmsRecordType;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.converter.ByteArrayHttpMessageConverter;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Every file that leaves the system is written to the audit trail: who took which file, and when.
 * It works on all endpoints that answer with a file, so a new one is covered without further code.
 * Where a service already wrote the download itself (documents, certificates, reports) nothing is added.
 */
@ControllerAdvice
@RequiredArgsConstructor
public class HandedOutFiles implements ResponseBodyAdvice<Object> {

    private static final String RECORDED = HandedOutFiles.class.getName() + ".recorded", ABOUT = HandedOutFiles.class.getName() + ".about";
    /** Empty forms and design samples carry no data. */
    private static final Pattern NO_DATA = Pattern.compile("/(template|sample|preview)(/|$)");

    private static final Map<AuditModule, String> RECORDS = Map.of(AuditModule.CAPA, "Capa", AuditModule.DEVIATION, "Deviation", AuditModule.INCIDENT, "Incident",
            AuditModule.CHANGE_CONTROL, "ChangeControl", AuditModule.MARKET_COMPLAINT, "MarketComplaint");

    private final AuditLogService audit;

    private record About(AuditModule module, String entityType, Long id, String number) {}

    /** Says which entry a file belongs to; call it before the file is returned. */
    public static void about(AuditModule module, String entityType, Long id, String number) { set(ABOUT, new About(module, entityType, id, number)); }

    /** This request's download or export is in the audit trail already. */
    public static void recorded(AuditAction action) {
        if (action == AuditAction.DOWNLOAD || action == AuditAction.EXPORT) set(RECORDED, true);
    }

    private static void set(String key, Object value) {
        RequestAttributes now = RequestContextHolder.getRequestAttributes();
        if (now != null) now.setAttribute(key, value, RequestAttributes.SCOPE_REQUEST);
    }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converter) {
        return ByteArrayHttpMessageConverter.class.isAssignableFrom(converter);
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter method, MediaType type, Class<? extends HttpMessageConverter<?>> converter,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        var disposition = response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION);
        if (body instanceof byte[] file && disposition != null && disposition.toLowerCase().startsWith("attachment")
                && request instanceof ServletServerHttpRequest s) {
            write(s.getServletRequest(), method.getContainingClass(), response.getHeaders().getContentDisposition().getFilename(), file.length);
        }
        return body;
    }

    private void write(HttpServletRequest req, Class<?> controller, String name, int size) {
        String uri = req.getRequestURI();
        if (req.getAttribute(RECORDED) != null || NO_DATA.matcher(uri).find()) return;
        Map<?, ?> path = req.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE) instanceof Map<?, ?> m ? m : Map.of();
        QmsRecordType list = path.get("recordType") instanceof String slug ? QmsAccess.typeOf(slug) : null;
        AuditModule module = list != null ? AuditModule.valueOf(list.name()) : moduleOf(controller.getName());
        About about = req.getAttribute(ABOUT) instanceof About a ? a : new About(module, RECORDS.get(module), number(path.containsKey("recordId") ? path.get("recordId") : path.get("id")), null);
        boolean export = uri.contains("/export") || list != null;
        String filter = filter(req);
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("file", name);
        facts.put("sizeBytes", size);
        if (filter != null) facts.put("chosen", filter);
        audit.record().action(export ? AuditAction.EXPORT : AuditAction.DOWNLOAD).module(about.module()).entity(about.entityType(), about.id())
                .description((export ? "Exported " : "Downloaded ") + name + (about.number() == null ? "" : " (" + about.number() + ")"))
                .newValue(facts).save();
    }

    /** What was chosen for the list, e.g. "status=OPEN, from=2027-01-01". */
    private static String filter(HttpServletRequest req) {
        String q = req.getQueryString();
        if (q == null || q.isBlank()) return null;
        String text = URLDecoder.decode(q, StandardCharsets.UTF_8).replace("&", ", ");
        return text.length() > 500 ? text.substring(0, 500) : text;
    }

    private static Long number(Object v) { return v != null && v.toString().matches("\\d{1,18}") ? Long.valueOf(v.toString()) : null; }

    private static AuditModule moduleOf(String controller) {
        if (controller.contains(".module.qms.capa."))          return AuditModule.CAPA;
        if (controller.contains(".module.qms.deviation."))     return AuditModule.DEVIATION;
        if (controller.contains(".module.qms.incident."))      return AuditModule.INCIDENT;
        if (controller.contains(".module.qms.changecontrol.")) return AuditModule.CHANGE_CONTROL;
        if (controller.contains(".module.qms.complaint."))     return AuditModule.MARKET_COMPLAINT;
        if (controller.contains(".module.qmsaudit."))          return AuditModule.QMS_AUDIT;
        if (controller.contains(".module.qms."))               return AuditModule.QMS;
        if (controller.contains(".module.lms."))               return AuditModule.TRAINING;
        if (controller.contains(".module.dms."))               return AuditModule.DOCUMENT;
        if (controller.contains(".module.reports."))           return AuditModule.REPORT;
        return AuditModule.SYSTEM;
    }
}
