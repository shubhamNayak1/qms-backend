package com.qms.common.product;

import com.qms.common.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The products this installation has, from the server setting APP_PRODUCTS.
 * Only BaserasTech changes it, on the server; it takes a restart. A product that
 * is off keeps its data, and shows it again when it is switched on.
 */
@Slf4j
@Component
public class Products {

    private final Set<Product> on;

    public Products(@Value("${app.products:DMS,LMS,QMS}") String setting) {
        EnumSet<Product> found = EnumSet.noneOf(Product.class);
        for (String name : setting.split(",")) {
            if (name.isBlank()) continue;
            try { found.add(Product.valueOf(name.trim().toUpperCase())); }
            catch (IllegalArgumentException e) {
                throw new IllegalStateException("APP_PRODUCTS has an unknown product \"" + name.trim()
                        + "\". Use one or more of " + Arrays.toString(Product.values()) + ", separated by commas.");
            }
        }
        if (found.isEmpty()) throw new IllegalStateException("APP_PRODUCTS is empty. Name at least one of " + Arrays.toString(Product.values()) + ".");
        on = Collections.unmodifiableSet(found);
        log.info("Products in this installation: {}", on);
    }

    public Set<Product> active() { return on; }

    /** What this installation is called on screens, in emails and on PDFs: "Baseras QMS" with everything, else what was bought, e.g. "Baseras DMS". */
    public String appName() { return "Baseras " + shortName(); }

    /** A text from the standard set-up, with the name of this installation in place of "Baseras QMS". */
    public String named(String text) { return text == null ? null : text.replace("Baseras QMS", appName()); }

    /** "QMS" with everything, "DMS" alone, "DMS & LMS" for two. */
    public String shortName() {
        return on.size() == Product.values().length ? "QMS" : on.stream().map(Product::name).collect(Collectors.joining(" & "));
    }

    public boolean isOn(Product product) { return on.contains(product); }

    /** The first product this method needs that is off, or null when it may run. */
    public Product missingFor(Class<?> type, Method method) {
        PartOf part = AnnotatedElementUtils.findMergedAnnotation(method, PartOf.class);
        Set<Product> needed = part != null ? Product.setOf(part.value()) : Product.neededBy(type);
        return needed.stream().filter(p -> !on.contains(p)).findFirst().orElse(null);
    }

    /** Only the parts of products that are on, in the order given. Shared pages ask these and nobody else. */
    public <T> List<T> activeParts(List<T> parts) {
        return parts.stream().filter(p -> on.containsAll(Product.neededBy(ClassUtils.getUserClass(p)))).toList();
    }

    /** Whether this record type, report, PDF area or message exists here; see {@link Product#ofArea}. */
    public boolean hasArea(String area) { return Product.ofArea(area).map(on::contains).orElse(true); }

    public void requireArea(String area) {
        Product.ofArea(area).filter(p -> !on.contains(p)).ifPresent(p -> { throw missing(p); });
    }

    public static AppException missing(Product p) {
        return AppException.forbidden(p.label() + " (" + p + ") is not part of this installation.");
    }

    /** A quality permission that needs documents as well. */
    private static final String LINKS_DOCUMENTS = "CHANGE_CONTROL_LINK_DOCUMENTS";

    public boolean allowsPermission(String module, String name) {
        if (LINKS_DOCUMENTS.equals(name) && !on.contains(Product.DMS)) return false;
        return on.size() == Product.values().length || Product.ofPermission(module, name).map(on::contains).orElse(true);
    }
}
