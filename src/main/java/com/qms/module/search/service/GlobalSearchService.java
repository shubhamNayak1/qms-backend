package com.qms.module.search.service;

import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.qms.capa.repository.CapaRepository;
import com.qms.module.qms.deviation.repository.DeviationRepository;
import com.qms.module.qms.incident.repository.IncidentRepository;
import com.qms.module.search.dto.GlobalSearchResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Block #28 — Cmd/Ctrl-K global search.
 *
 * Runs a case-insensitive LIKE match against each record type's
 * record_number and title and bundles the first few per type. The
 * frontend bucket-filter chooses which types to query; we never run
 * one of them unless the kinds filter includes it.
 *
 * At ~tens of thousands of rows per type, LIKE across text columns is
 * still cheap. A full-text index (pg_trgm, tsvector) is a Phase-3
 * move; this block ships the endpoint and the shape.
 */
@Service
@RequiredArgsConstructor
public class GlobalSearchService {

    private static final int LIMIT_PER_KIND = 8;

    private final CapaRepository        capaRepo;
    private final DeviationRepository   deviationRepo;
    private final IncidentRepository    incidentRepo;
    private final DocumentRepository    docRepo;
    private final com.qms.module.dms.service.DocumentAccessService docAccess;

    @Transactional(readOnly = true)
    public GlobalSearchResult search(String query, Set<String> kinds) {
        List<GlobalSearchResult.Hit> hits = new ArrayList<>();
        if (query == null || query.isBlank()) {
            return GlobalSearchResult.builder().hits(hits).query(query).totalHits(0).build();
        }
        String like = "%" + query.toLowerCase() + "%";
        boolean all = kinds == null || kinds.isEmpty();

        if (all || kinds.contains("CAPA")) {
            capaRepo.findAll().stream()
                    .filter(c -> !Boolean.TRUE.equals(c.getIsDeleted()))
                    .filter(c -> matches(c.getRecordNumber(), c.getTitle(), like))
                    .limit(LIMIT_PER_KIND)
                    .forEach(c -> hits.add(new GlobalSearchResult.Hit(
                            "CAPA", c.getId(), c.getRecordNumber(), c.getTitle(),
                            c.getStatus() != null ? c.getStatus().name() : null,
                            "/qms/capa/" + c.getId())));
        }
        if (all || kinds.contains("DEVIATION")) {
            deviationRepo.findAll().stream()
                    .filter(d -> !Boolean.TRUE.equals(d.getIsDeleted()))
                    .filter(d -> matches(d.getRecordNumber(), d.getTitle(), like))
                    .limit(LIMIT_PER_KIND)
                    .forEach(d -> hits.add(new GlobalSearchResult.Hit(
                            "DEVIATION", d.getId(), d.getRecordNumber(), d.getTitle(),
                            d.getStatus() != null ? d.getStatus().name() : null,
                            "/qms/deviation/" + d.getId())));
        }
        if (all || kinds.contains("INCIDENT")) {
            incidentRepo.findAll().stream()
                    .filter(i -> !Boolean.TRUE.equals(i.getIsDeleted()))
                    .filter(i -> matches(i.getRecordNumber(), i.getTitle(), like))
                    .limit(LIMIT_PER_KIND)
                    .forEach(i -> hits.add(new GlobalSearchResult.Hit(
                            "INCIDENT", i.getId(), i.getRecordNumber(), i.getTitle(),
                            i.getStatus() != null ? i.getStatus().name() : null,
                            "/qms/incident/" + i.getId())));
        }
        if (all || kinds.contains("DOC")) {
            docRepo.findAll(docAccess.readableSpec()).stream()
                    .filter(d -> !Boolean.TRUE.equals(d.getIsDeleted()))
                    .filter(d -> matches(d.getDocNumber(), d.getTitle(), like))
                    .limit(LIMIT_PER_KIND)
                    .forEach(d -> hits.add(new GlobalSearchResult.Hit(
                            "DOC", d.getId(), d.getDocNumber(), d.getTitle(),
                            d.getStatus() != null ? d.getStatus().name() : null,
                            "/dms/documents/" + d.getId())));
        }
        return GlobalSearchResult.builder()
                .hits(hits)
                .query(query)
                .totalHits(hits.size())
                .build();
    }

    private static boolean matches(String rn, String title, String like) {
        String q = like.replace("%", "").toLowerCase();
        if (q.isEmpty()) return false;
        return (rn != null && rn.toLowerCase().contains(q))
            || (title != null && title.toLowerCase().contains(q));
    }
}
