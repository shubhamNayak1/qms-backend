package com.qms.module.dms.copy;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** One step in the life of a copy. Never changed afterwards. */
@Entity
@Table(name = "dms_copy_events")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class CopyEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "copy_id", nullable = false, updatable = false) private Long copyId;
    /** ISSUED, OPENED, RECEIVED, TRANSFERRED, RECALLED, REPLACED or a closing CopyStatus. */
    @Column(name = "action",  nullable = false, updatable = false) private String action;
    @Column(name = "note",    updatable = false) private String note;
    /** Keeper and place after this step; empty for steps from before it was kept. */
    @Column(name = "place",   updatable = false) private String place;
    @Column(name = "by_id",   updatable = false) private Long byId;
    @Column(name = "by_name", nullable = false, updatable = false) private String byName;
    @Column(name = "at",      nullable = false, updatable = false) private LocalDateTime at;
}
