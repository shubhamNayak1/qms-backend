package com.qms.common.base;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedBy;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.io.Serializable;
import java.time.LocalDateTime;

@Getter
@Setter
@MappedSuperclass
@EntityListeners({AuditingEntityListener.class, TextLimits.class})
public abstract class BaseEntity implements Serializable {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @LastModifiedDate
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @CreatedBy
    @Column(name = "created_by", updatable = false, length = 100)
    private String createdBy;

    @LastModifiedBy
    @Column(name = "updated_by", length = 100)
    private String updatedBy;

    /**
     * Nothing in this system is removed. A row with this flag set is
     * <em>disabled</em> (settings, master data) or <em>voided</em> (a row
     * inside a QMS record): it stays in the database, is skipped by business
     * logic, and can be shown again. The column keeps its historical name.
     */
    @Column(name = "is_deleted", nullable = false)
    private Boolean isDeleted = false;

    /** True when the row is switched off; exposed to the UI as "disabled". */
    @com.fasterxml.jackson.annotation.JsonProperty(value = "disabled",
            access = com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY)
    public boolean isDisabled() {
        return Boolean.TRUE.equals(isDeleted);
    }
}
