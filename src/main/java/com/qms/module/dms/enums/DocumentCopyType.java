package com.qms.module.dms.enums;

/**
 * Phase 4 Stage 8A (UR-10) — DMS copy type.
 *
 * Pharma SOP distribution distinguishes three copy forms. Each is
 * stamped onto the PDF before handoff so the reader can tell at a
 * glance which flavour they're holding; auditors insist on the
 * distinction.
 *
 * <ul>
 *   <li>{@link #CONTROLLED} — the official traceable copy. Serial-numbered
 *       (recipient stamped on every page), logged to the download register,
 *       requires acknowledgement. Only this copy is current for execution.</li>
 *   <li>{@link #UNCONTROLLED} — "FOR REFERENCE ONLY" copy. Carries the
 *       banner on every page so it can't be mistaken for the controlled
 *       copy during an audit. No recipient stamped.</li>
 *   <li>{@link #DISPLAY} — read-only reference for shop-floor display
 *       boards. Carries "DISPLAY COPY — NOT FOR DISTRIBUTION" so a
 *       photocopied page can't walk off as a controlled copy.</li>
 * </ul>
 */
public enum DocumentCopyType {
    CONTROLLED,
    UNCONTROLLED,
    DISPLAY;

    /**
     * Only CONTROLLED stamps require a recipient name — the serial
     * tie-back to the download register.
     */
    public boolean requiresRecipient() {
        return this == CONTROLLED;
    }
}
