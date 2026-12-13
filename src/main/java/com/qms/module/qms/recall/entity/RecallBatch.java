package com.qms.module.qms.recall.entity;

import com.qms.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

@Entity
@Table(name = "qms_recall_batch")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class RecallBatch extends BaseEntity {

    public enum Disposition { QUARANTINE, DESTRUCTION, REWORK, RETURN_TO_VENDOR }

    @Column(name = "recall_id", nullable = false) private Long recallId;

    @Column(name = "batch_number",    nullable = false, length = 80) private String batchNumber;
    @Column(name = "manufactured_on")                                  private LocalDate manufacturedOn;
    @Column(name = "expires_on")                                       private LocalDate expiresOn;
    @Column(name = "quantity_shipped")                                 private Integer quantityShipped;
    @Column(name = "quantity_in_market")                               private Integer quantityInMarket;
    @Column(name = "quantity_recovered")                               private Integer quantityRecovered;

    @Enumerated(EnumType.STRING)
    @Column(name = "disposition", length = 30)
    private Disposition disposition;

    @Column(name = "notes", columnDefinition = "TEXT") private String notes;
}
