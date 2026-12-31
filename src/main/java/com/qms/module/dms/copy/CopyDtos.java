package com.qms.module.dms.copy;

import com.qms.module.dms.enums.DocumentCopyType;
import com.qms.module.dms.enums.DocumentStatus;
import jakarta.validation.constraints.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Set;

public final class CopyDtos {
    private CopyDtos() {}

    /** Who keeps the copy and where: a user ({@code custodianId}) or a name, a department, a location. */
    public record Keeper(Long custodianId, @Size(max = 150) String custodianName,
                         @Size(max = 150) String department, @Size(max = 150) String location) {}

    public record Issue(@NotNull(message = "Choose the type of copy") DocumentCopyType type,
                        DocumentCopy.Medium medium,
                        @Min(value = 1, message = "Issue at least 1 copy") @Max(value = 25, message = "Issue at most 25 copies at once") Integer quantity,
                        @NotNull(message = "Say who gets the copy or where it goes") Keeper keeper,
                        @NotBlank(message = "Write why the copy is issued") @Size(max = 1000) String reason,
                        LocalDate expiresOn, Long requestId,
                        @Size(max = 500, message = "The statement can have up to 500 characters") String statement) {}

    public record Replace(@NotNull(message = "Choose what happened to the old copy") CopyStatus outcome,
                          @NotBlank(message = "Write why the copy is replaced") @Size(max = 1000) String reason) {}

    public record Reprint(@NotBlank(message = "Write why the copy is printed again") @Size(max = 900) String reason) {}

    public record Close(@NotNull(message = "Choose what happened to the copy") CopyStatus outcome,
                        @NotBlank(message = "Write a remark") @Size(max = 1000) String note) {}

    public record Transfer(@NotNull(message = "Say who gets the copy or where it goes") Keeper keeper,
                           @NotBlank(message = "Write why the copy moves") @Size(max = 1000) String reason) {}

    public record Recall(@NotBlank(message = "Write why the copy is recalled") @Size(max = 1000) String reason, LocalDate returnBy) {}

    public record Ask(@NotNull @Min(value = 1, message = "Ask for at least 1 copy") @Max(value = 25, message = "Ask for at most 25 copies") Integer quantity,
                      @Size(max = 150) String department, @Size(max = 150) String location,
                      @NotBlank(message = "Write why you need the copy") @Size(max = 1000) String reason) {}

    /** {@code actions}: what the signed-in person can do with this copy now. */
    public record Copy(Long id, String copyNumber, DocumentCopyType type, DocumentCopy.Medium medium, CopyStatus status,
                       Long documentId, String docNumber, String version, String title,
                       Long custodianId, String custodianName, String department, String location, String reason, LocalDate expiresOn,
                       String issuedByName, LocalDateTime issuedAt, LocalDateTime receivedAt,
                       LocalDateTime recalledAt, String recallReason, LocalDate returnBy, boolean overdue,
                       LocalDateTime closedAt, String closedByName, String closingNote,
                       String replaces, String replacedBy, String statement, int printCount, Set<String> actions) {}

    public record Request(Long id, Long documentId, String docNumber, String version, String title, DocumentStatus documentStatus,
                          Integer quantity, String department, String location, String reason, CopyRequest.Status status,
                          Long requestedById, String requestedByName, LocalDateTime requestedAt,
                          String decidedByName, LocalDateTime decidedAt, String decisionNote) {}

    public record Counts(long open, long recalled, long overdue, long requests) {}

    /** Answer to a scanned code. {@code result}: CURRENT, OLD, NOT_EFFECTIVE, COPY_RECALLED or COPY_CLOSED. */
    public record Check(String result, String docNumber, String version, String title, DocumentStatus status,
                        String currentVersion, Long currentId, LocalDate effectiveDate,
                        String copyNumber, String copyType, String copyStatus, String place, LocalDate expiresOn) {}
}
