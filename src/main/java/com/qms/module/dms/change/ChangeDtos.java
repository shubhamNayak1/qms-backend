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
                        LocalDate wantedBy, ChangeRequest.Category category, Boolean urgent) {}

    /** @param id empty for an area that is added */
    public record Answer(Long id, @Size(max = 150) String area, Boolean affected,
                         @Size(max = 500, message = "An action can have up to 500 characters") String action, Long responsibleId, LocalDate dueOn) {}

    public record Assess(@NotNull @Size(max = 50) List<@Valid Answer> items) {}

    public record Decide(@NotNull Boolean accept, @Size(max = 1000) String note) {}

    /** Not decided yet: a question to the requester, or put off until a day. */
    public record Ask(@NotBlank(message = "Write what you need to know") @Size(max = 1000, message = "A question can have up to 1000 characters") String question) {}
    public record Answers(@NotBlank(message = "Write the answer") @Size(max = 2000, message = "An answer can have up to 2000 characters") String answer) {}
    public record Defer(@NotNull(message = "Choose the day") LocalDate until, @NotBlank(message = "Write why it is put off") @Size(max = 1000) String reason) {}

    public record Note(@Size(max = 500, message = "The remark can have up to 500 characters") String note) {}

    public record Item(Long id, String area, Boolean affected, String action, Long responsibleId, String responsibleName,
                       LocalDate dueOn, boolean overdue, LocalDateTime doneAt, String doneByName, String doneNote, boolean mayFinish) {}

    public record Step(String action, String note, String byName, LocalDateTime at) {}
    public record File(Long id, String name, Long size, String addedByName, LocalDateTime addedAt) {}
    /** @param id of the version to open; null when this person can't open it */
    public record Dependent(Long id, String docNumber, String title, String version, String kind, String ownerName) {}

    /** What only the page of one request shows. */
    public record Detail(View request, List<Step> steps, List<File> files, List<Dependent> dependents) {}

    /** @param problem why the request can't be accepted or its version can't be made effective yet */
    public record View(Long id, String number, ChangeRequest.Kind kind, ChangeRequest.Status status, String docNumber, Long currentId,
                       String title, String reason, ChangeRequest.Category category, boolean urgent, LocalDate deferredUntil, LocalDate wantedBy, Long documentId, String documentVersion, String documentStatus,
                       Long requestedById, String requestedByName, LocalDateTime requestedAt, String decidedByName, LocalDateTime decidedAt,
                       String decisionNote, String closedByName, LocalDateTime closedAt, String closingNote,
                       int openActions, boolean overdue, boolean waitsForMe, String problem, Set<String> actions, List<Item> items) {}
}
