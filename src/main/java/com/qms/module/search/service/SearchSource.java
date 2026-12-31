package com.qms.module.search.service;

import com.qms.module.search.dto.GlobalSearchResult.Hit;

import java.util.List;
import java.util.function.Predicate;

/** What one product finds for the search box. The search asks the products this installation has. */
public interface SearchSource {

    int LIMIT_PER_KIND = 8;

    /** @param text in lower case, never blank; @param wanted the kinds to look in, e.g. CAPA or DOC */
    List<Hit> find(String text, Predicate<String> wanted);
}
