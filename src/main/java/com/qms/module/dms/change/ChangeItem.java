package com.qms.module.dms.change;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** One area of the impact assessment, with the action it needs when it is affected. */
@Entity
@Table(name = "dms_change_items")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ChangeItem {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "request_id", nullable = false, updatable = false) private Long requestId;
    @Column(nullable = false, updatable = false) private String area;
    /** null until someone answered. */
    private Boolean affected;
    private String action;
    @Column(name = "responsible_id") private Long responsibleId;
    @Column(name = "responsible_name") private String responsibleName;
    @Column(name = "due_on") private LocalDate dueOn;
    @Column(name = "done_at") private LocalDateTime doneAt;
    @Column(name = "done_by_name") private String doneByName;
    @Column(name = "done_note") private String doneNote;

    public boolean open() { return Boolean.TRUE.equals(affected) && doneAt == null; }
}
