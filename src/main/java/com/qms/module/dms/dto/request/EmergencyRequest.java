package com.qms.module.dms.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/** @param checkBy last day for the approval afterwards; 5 days ahead when empty */
public record EmergencyRequest(@NotBlank(message = "Write why this can't wait for the approval") @Size(max = 1000) String reason, LocalDate checkBy) {}
