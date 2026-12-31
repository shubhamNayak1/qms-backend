package com.qms.module.qms.overview;

import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.search.dto.GlobalSearchResult.Hit;
import com.qms.module.search.service.SearchSource;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

@Component
@Order(1)
@RequiredArgsConstructor
public class QmsSearch implements SearchSource {

    /** Kind, entity, page. */
    private static final String[][] TYPES = {
        {"CAPA", "Capa", "/qms/capa/"}, {"DEVIATION", "Deviation", "/qms/deviation/"}, {"INCIDENT", "Incident", "/qms/incident/"},
        {"CHANGE_CONTROL", "ChangeControl", "/qms/change-control/"}, {"MARKET_COMPLAINT", "MarketComplaint", "/qms/market-complaint/"}};

    private final EntityManager em;
    private final QmsAccess     access;

    @Override
    public List<Hit> find(String text, Predicate<String> wanted) {
        List<Hit> hits = new ArrayList<>();
        Predicate<QmsRecord> visible = access.viewer();
        for (String[] t : TYPES) {
            if (!wanted.test(t[0])) continue;
            // Only records the person may open; the newest matches are looked through.
            em.createQuery("SELECT r FROM " + t[1] + " r WHERE r.isDeleted = FALSE"
                            + " AND (LOCATE(:q, LOWER(r.recordNumber)) > 0 OR LOCATE(:q, LOWER(r.title)) > 0) ORDER BY r.id DESC", QmsRecord.class)
                    .setParameter("q", text).setMaxResults(200).getResultStream()
                    .filter(visible).limit(LIMIT_PER_KIND)
                    .forEach(r -> hits.add(new Hit(t[0], r.getId(), r.getRecordNumber(), r.getTitle(),
                            r.getStatus() == null ? null : r.getStatus().name(), t[2] + r.getId())));
        }
        return hits;
    }
}
