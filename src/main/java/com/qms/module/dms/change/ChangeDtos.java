package com.qms.module.dms.change;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

public final class ChangeDtos {
    private ChangeDtos() {}

    /** @param documentId the document to change or retire; empty for a new one */
    public record Raise(@NotNull ChangeRequest.Kind kind, Long documentId, @Size(max = 300) String title,
                        @NotBlank(message = "Write the reason") @Size(max = 2000, message = "The reason can have up to 2000 characters") String reason,
                        LocalDate wantedBy) {}

    /** @param id empty for an area that is added */
    public record Answer(Long id, @Size(max = 150) String area, Boolean affected,
                         @Size(max = 500, message = "An action can have up to 500 characters") String action, Long responsibleId, LocalDate dueOn) {}

    public record Assess(@NotNull @Size(max = 50) List<@Valid Answer> items) {}

    public record Decide(@NotNull Boolean accept, @Size(max = 1000) String note) {}

    public record Note(@Size(max = 500, message = "The remark can have up to 500 characters") String note) {}

    public record Item(Long id, String area, Boolean affected, String action, Long responsibleId, String responsibleName,
                       LocalDate dueOn, boolean overdue, LocalDateTime doneAt, String doneByName, String doneNote, boolean mayFinish) {}

    /** @param problem why the request can't be accepted or its version can't be made effective yet */
    public record View(Long id, String number, ChangeRequest.Kind kind, ChangeRequest.Status status, String docNumber, Long currentId,
                       String title, String reason, LocalDate wantedBy, Long documentId, String documentVersion, String documentStatus,
                       Long requestedById, String requestedByName, LocalDateTime requestedAt, String decidedByName, LocalDateTime decidedAt,
                       String decisionNote, String closedByName, LocalDateTime closedAt, String closingNote,
                       int openActions, boolean overdue, boolean waitsForMe, String problem, Set<String> actions, List<Item> items) {}
}
