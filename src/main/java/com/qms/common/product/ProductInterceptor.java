package com.qms.common.product;

import com.qms.common.exception.AppException;
import com.qms.module.org.service.OrgSecurityService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Refuses every request for a product this installation does not have, for
 * everyone. It looks at the code that would answer, not at the address, so a new
 * endpoint is covered without being listed anywhere.
 */
@Component
@RequiredArgsConstructor
public class ProductInterceptor implements HandlerInterceptor {

    private final Products products;
    private final OrgSecurityService orgSecurity;

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
        if (!(handler instanceof HandlerMethod m)) return true;
        Product missing = products.missingFor(m.getBeanType(), m.getMethod());
        if (missing != null) throw Products.missing(missing);
        if (m.hasMethodAnnotation(ClientStaffOnly.class) && orgSecurity.isSuperAdmin()) {
            throw AppException.forbidden(VENDOR_CANNOT_SIGN);
        }
        return true;
    }

    public static final String VENDOR_CANNOT_SIGN = "The BaserasTech support account sets the system up. It can't approve, "
            + "review or sign quality records. Sign in as the responsible person.";
}
