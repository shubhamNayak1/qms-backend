package com.qms.module.dms.dto.response;


import java.time.LocalDateTime;

/** How numbers are built for one document type, and the number the next upload gets. */
public record DocNumberRuleResponse(String category, String prefix, String datePattern, int sequenceWidth,
                                    String separator, boolean withDepartment, boolean withSite, boolean custom, String nextNumber,
                                    String updatedBy, LocalDateTime updatedAt) {}
