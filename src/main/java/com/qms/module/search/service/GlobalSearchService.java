package com.qms.module.search.service;

import com.qms.common.product.Products;
import com.qms.module.search.dto.GlobalSearchResult;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** The Cmd/Ctrl-K search: a few matches by number or title from each product that is on. */
@Service
@RequiredArgsConstructor
public class GlobalSearchService {

    private final Products           products;
    private final List<SearchSource> sources;   // one per product, in display order

    @Transactional(readOnly = true)
    public GlobalSearchResult search(String query, Set<String> kinds) {
        List<GlobalSearchResult.Hit> hits = new ArrayList<>();
        String text = query == null ? "" : query.toLowerCase().replace("%", "");
        if (!text.isBlank()) {
            products.activeParts(sources).forEach(s ->
                    hits.addAll(s.find(text, kind -> kinds == null || kinds.isEmpty() || kinds.contains(kind))));
        }
        return GlobalSearchResult.builder().hits(hits).query(query).totalHits(hits.size()).build();
    }
}
