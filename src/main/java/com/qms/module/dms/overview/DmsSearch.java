package com.qms.module.dms.overview;

import com.qms.module.dms.entity.Document;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.service.DocumentAccessService;
import com.qms.module.search.dto.GlobalSearchResult.Hit;
import com.qms.module.search.service.SearchSource;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.Predicate;

@Component
@Order(2)
@RequiredArgsConstructor
public class DmsSearch implements SearchSource {

    private final DocumentRepository    documents;
    private final DocumentAccessService access;

    @Override
    public List<Hit> find(String text, Predicate<String> wanted) {
        if (!wanted.test("DOC")) return List.of();
        Specification<Document> matches = (root, query, cb) -> cb.and(cb.isFalse(root.get("isDeleted")),
                cb.or(cb.gt(cb.locate(cb.lower(root.get("docNumber")), text), 0), cb.gt(cb.locate(cb.lower(root.get("title")), text), 0)));
        return documents.findAll(access.readableSpec().and(matches), PageRequest.of(0, LIMIT_PER_KIND, Sort.by("id"))).stream()
                .map(d -> new Hit("DOC", d.getId(), d.getDocNumber(), d.getTitle(),
                        d.getStatus() == null ? null : d.getStatus().name(), "/dms?doc=" + d.getId())).toList();
    }
}
