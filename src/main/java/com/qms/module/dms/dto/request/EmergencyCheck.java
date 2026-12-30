package com.qms.module.dms.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** The approval after an emergency release. */
public record EmergencyCheck(@NotNull Boolean approved, @Size(max = 1000) String comments) {}
