package com.qms.module.dms.change;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** One step in the life of a request. Never changed afterwards. */
@Entity
@Table(name = "dms_change_events")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class ChangeStep {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "request_id", nullable = false, updatable = false) private Long requestId;
    /** ASKED, QUESTION, ANSWERED, DEFERRED, RESUMED, FILE or the status a decision led to. */
    @Column(nullable = false, updatable = false) private String action;
    @Column(updatable = false) private String note;
    @Column(name = "by_id", updatable = false) private Long byId;
    @Column(name = "by_name", nullable = false, updatable = false) private String byName;
    @Column(nullable = false, updatable = false) private LocalDateTime at;
}
