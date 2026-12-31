package com.qms.common.product;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/** What a customer can buy, alone or together. Everything else is part of every installation. */
public enum Product {
    DMS("Document management", "com.qms.module.dms."),
    LMS("Training", "com.qms.module.lms."),
    QMS("Quality management", "com.qms.module.qms.", "com.qms.module.qmsaudit.");

    private final String label;
    private final String[] packages;

    Product(String label, String... packages) {
        this.label = label;
        this.packages = packages;
    }

    public String label() { return label; }

    /** The products a class needs: its {@link PartOf}, or else the product whose code it is. */
    public static Set<Product> neededBy(Class<?> type) {
        PartOf part = type.getAnnotation(PartOf.class);
        if (part != null) return setOf(part.value());
        String name = type.getName();
        return Arrays.stream(values()).filter(p -> Arrays.stream(p.packages).anyMatch(name::startsWith))
                .findFirst().<Set<Product>>map(EnumSet::of).orElse(Set.of());
    }

    private static final Set<String> QMS_AREAS = Set.of("CAPA", "DEVIATION", "INCIDENT", "CHANGE_CONTROL", "MARKET_COMPLAINT",
            "COMPLAINT", "OOS", "OOT", "RISK", "RECALL", "SUPPLIER", "EQUIPMENT", "APR", "MANAGEMENT_REVIEW", "COMMENT_MENTION");
    private static final Set<String> LMS_AREAS = Set.of("TRAINING", "CERTIFICATES", "PROGRAMS");

    /**
     * The product behind the name of a record type, report, PDF area or message,
     * e.g. CAPA, RECORD_DUE_SOON, DOCUMENT_COPIES or LMS_ENROLLMENT. Empty when
     * every installation has it.
     */
    public static Optional<Product> ofArea(String area) {
        if (area == null) return Optional.empty();
        String a = area.toUpperCase();
        if (QMS_AREAS.contains(a) || a.startsWith("QMS") || a.startsWith("RECORD_") || a.startsWith("WORKFLOW_")) return Optional.of(QMS);
        if (LMS_AREAS.contains(a) || a.startsWith("LMS")) return Optional.of(LMS);
        return a.startsWith("DOCUMENT") || a.startsWith("DMS") ? Optional.of(DMS) : Optional.empty();
    }

    static Set<Product> setOf(Product[] products) {
        return products.length == 0 ? Set.of() : EnumSet.copyOf(Arrays.asList(products));
    }

    /** The product a permission belongs to, e.g. module QMS_CAPA or the menu permission MOD_QMS. */
    public static Optional<Product> ofPermission(String module, String name) {
        return Arrays.stream(values()).filter(p -> p.name().equals(module)
                || (module != null && module.startsWith(p.name() + "_")) || ("MOD_" + p.name()).equals(name)).findFirst();
    }
}
