package com.qms.module.dms.personal;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** Search words and filters someone uses again. The query is what the screen sends back to itself. */
@Entity
@Table(name = "dms_saved_searches")
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class SavedSearch {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "user_id", nullable = false) private Long userId;
    @Column(nullable = false, length = 100) private String name;
    @Column(nullable = false, columnDefinition = "TEXT") private String query;
    @Column(nullable = false) private Boolean active;
    @Column(name = "changed_at", nullable = false) private LocalDateTime changedAt;
}
