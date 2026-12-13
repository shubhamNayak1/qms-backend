package com.qms.module.search.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * Block #28 — one envelope for every Cmd/Ctrl-K result. The UI buckets
 * rows by kind for the result-type filter without having to call a
 * second endpoint.
 */
@Data
@Builder
public class GlobalSearchResult {
    @Builder.Default
    private List<Hit> hits = List.of();
    private String query;
    private int    totalHits;

    @Data
    @AllArgsConstructor
    public static class Hit {
        private String kind;        // CAPA / DEVIATION / INCIDENT / CHANGE_CONTROL / DOC / PROGRAM
        private Long   id;
        private String recordNumber;
        private String title;
        private String status;
        private String deepLink;    // frontend URL hint
    }
}
