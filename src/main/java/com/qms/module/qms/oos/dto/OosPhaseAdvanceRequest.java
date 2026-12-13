package com.qms.module.qms.oos.dto;

import lombok.Data;

/**
 * Advance payload — captures the narrative for the CURRENT phase, then the
 * service moves oos_phase forward (IA → IB → II → III) or terminates via
 * the outcome field when the investigation reaches a decision.
 */
@Data
public class OosPhaseAdvanceRequest {
    private String narrative;              // narrative being recorded for the current phase
    private String signaturePassword;      // Part-11 e-sign forward
    private String outcome;                // INVALIDATED / CONFIRMED_OOS / INCONCLUSIVE — terminates
    private String outcomeJustification;
    private Long   linkedCapaId;           // when outcome = CONFIRMED_OOS
}
