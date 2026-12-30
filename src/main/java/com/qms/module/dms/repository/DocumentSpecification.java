package com.qms.module.dms.repository;

import com.qms.module.dms.copy.CopyStatus;
import com.qms.module.dms.copy.DocumentCopy;
import com.qms.module.dms.entity.Document;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

public final class DocumentSpecification {

    private DocumentSpecification() {}

    public static Specification<Document> filter(DocumentFilter f) {
        return (root, query, cb) -> {
            List<Predicate> all = new ArrayList<>();
            if (f.getStatus() != null) all.add(cb.equal(root.get("status"), f.getStatus()));
            if (has(f.getCategory())) all.add(cb.equal(root.get("category"), f.getCategory()));
            if (has(f.getDepartment())) all.add(cb.equal(root.get("department"), f.getDepartment()));
            if (f.getOwnerId() != null) all.add(cb.equal(root.get("ownerId"), f.getOwnerId()));
            if (has(f.getVersion())) all.add(cb.equal(root.get("version"), f.getVersion().trim().replaceFirst("^[vV]", "")));
            if (f.getEffectiveFrom() != null) all.add(cb.greaterThanOrEqualTo(root.<LocalDate>get("effectiveDate"), f.getEffectiveFrom()));
            if (f.getEffectiveTo() != null) all.add(cb.lessThanOrEqualTo(root.<LocalDate>get("effectiveDate"), f.getEffectiveTo()));
            if (f.getReviewFrom() != null) all.add(cb.greaterThanOrEqualTo(root.<LocalDate>get("reviewDate"), f.getReviewFrom()));
            if (f.getReviewTo() != null) all.add(cb.lessThanOrEqualTo(root.<LocalDate>get("reviewDate"), f.getReviewTo()));
            if (f.getCopies() != null) {
                Subquery<Long> held = query.subquery(Long.class);
                var copy = held.from(DocumentCopy.class);
                held.select(copy.get("documentId")).where(cb.equal(copy.get("documentId"), root.get("id")),
                        copy.get("status").in(f.getCopies() == DocumentFilter.Copies.RECALLED
                                ? List.of(CopyStatus.RECALLED) : List.of(CopyStatus.ISSUED, CopyStatus.RECALLED)));
                all.add(f.getCopies() == DocumentFilter.Copies.NONE ? cb.not(cb.exists(held)) : cb.exists(held));
            }
            if (has(f.getSearch())) {
                String pattern = "%" + f.getSearch().trim().toLowerCase() + "%";
                List<Predicate> any = new ArrayList<>(Stream.of("title", "docNumber", "tags", "process", "site")
                        .map(c -> cb.like(cb.lower(root.get(c)), pattern)).toList());
                if (f.getTextMatches() != null && !f.getTextMatches().isEmpty()) any.add(root.get("id").in(f.getTextMatches()));
                all.add(cb.or(any.toArray(Predicate[]::new)));
            }
            if (f.isFavourites()) {
                Subquery<Long> mine = query.subquery(Long.class);
                var fav = mine.from(com.qms.module.dms.personal.Favourite.class);
                all.add(cb.exists(mine.select(fav.get("id")).where(cb.equal(fav.get("docNumber"), root.get("docNumber")),
                        cb.equal(fav.get("userId"), f.getUserId()), cb.isTrue(fav.get("active")))));
            }
            if (f.getKeep() == DocumentFilter.Keep.ON_HOLD) {
                Subquery<Long> held = query.subquery(Long.class);
                var hold = held.from(com.qms.module.dms.retention.LegalHold.class);
                all.add(cb.exists(held.select(hold.get("id")).where(cb.equal(hold.get("docNumber"), root.get("docNumber")), cb.isNull(hold.get("liftedAt")))));
            } else {
                all.add(f.getKeep() == DocumentFilter.Keep.ARCHIVED ? cb.isNotNull(root.get("archivedAt")) : cb.isNull(root.get("archivedAt")));
                if (f.getKeep() == DocumentFilter.Keep.RETENTION_ENDED) all.add(cb.lessThan(root.<LocalDate>get("retainUntil"), LocalDate.now(com.qms.common.util.ZoneIds.app())));
            }
            return cb.and(all.toArray(Predicate[]::new));
        };
    }

    private static boolean has(String s) { return s != null && !s.isBlank(); }
}
