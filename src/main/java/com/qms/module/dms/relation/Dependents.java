package com.qms.module.dms.relation;

import com.qms.common.util.ZoneIds;
import com.qms.module.dms.access.Me;
import com.qms.module.dms.entity.Document;
import com.qms.module.dms.event.DocumentEvent;
import com.qms.module.dms.repository.DocumentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.*;

/** The documents that point at another one, and what happens to them when that one changes. */
@Component
@RequiredArgsConstructor
public class Dependents {

    private final DocumentRelationRepository relations;
    private final RelationCheckRepository    checks;
    private final DocumentRepository         documents;
    private final ApplicationEventPublisher  events;

    /** @param doc the version in use, or else the newest one that is not closed */
    public record Dependent(DocumentRelation relation, Document doc) {}

    public List<Dependent> of(String docNumber) {
        return relations.findActiveOf(docNumber).stream().filter(r -> r.getOtherNumber().equals(docNumber))
                .map(r -> inUse(r.getDocNumber()).map(d -> new Dependent(r, d)).orElse(null)).filter(Objects::nonNull).toList();
    }

    public Optional<Document> inUse(String docNumber) {
        List<Document> open = documents.findAllVersionsByDocNumber(docNumber).stream().filter(d -> !d.isTerminal()).toList();
        return open.stream().filter(Document::isEffective).findFirst().or(() -> open.stream().findFirst());
    }

    /** Asks the owner of every document that depends on this one to check it. {@code what}: "version 2.0 is effective". */
    public void changed(Document source, String what) {
        for (Dependent d : of(source.getDocNumber())) {
            RelationCheck c = checks.findFirstByRelationIdAndCheckedAtIsNull(d.relation().getId())
                    .orElseGet(() -> RelationCheck.builder().relationId(d.relation().getId()).docNumber(d.relation().getDocNumber()).otherNumber(source.getDocNumber()).build());
            c.setWhat(what);
            c.setSince(ZoneIds.nowApp());
            checks.save(c);
            events.publishEvent(DocumentEvent.of(DocumentEvent.Kind.RELATED_CHANGED, d.doc().getId(), Me.id(), source.getDocNumber() + ", " + source.getTitle() + ": " + what));
        }
    }

    public List<RelationCheck> openChecks() { return checks.findByCheckedAtIsNull(); }
}
