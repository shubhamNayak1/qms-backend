package com.qms.module.qms.duty;

import com.qms.common.exception.AppException;

/** A record on which QA says whether a CAPA is required. */
public interface CapaFlag {
    Boolean getCapaRequired();
    void setCapaRequired(Boolean required);
    String getCapaNotNeededReason();
    void setCapaNotNeededReason(String reason);
    String getCapaNotNeededBy();
    void setCapaNotNeededBy(String name);

    /** The number of the CAPA noted on the record, or null. */
    String capaNumber();
    void capaNumber(String number);

    /** What a form sends. Once on, it goes off only with a reason (RecordDuties). */
    default void takeCapaRequired(Boolean wanted) {
        if (wanted == null) return;
        if (!wanted && Boolean.TRUE.equals(getCapaRequired()))
            throw AppException.badRequest("CAPA required is on. To switch it off, use \"No CAPA needed\" under \"Still to do\" and give the reason.");
        setCapaRequired(wanted);
        if (wanted) { setCapaNotNeededReason(null); setCapaNotNeededBy(null); }
    }
}
