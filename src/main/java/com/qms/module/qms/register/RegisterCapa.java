package com.qms.module.qms.register;

import com.qms.common.enums.Priority;
import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.module.qms.capa.dto.request.CapaRequest;
import com.qms.module.qms.capa.dto.response.CapaResponse;
import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.qms.capa.repository.CapaRepository;
import com.qms.module.qms.capa.service.CapaService;
import com.qms.module.qms.common.access.QmsAction;
import com.qms.module.qms.common.notify.QmsMails;
import com.qms.module.qms.common.notify.QmsNextPeople;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** The CAPA that deals with an entry of a register. */
@Component
@RequiredArgsConstructor
public class RegisterCapa {

    private final CapaService    capas;
    private final CapaRepository repo;
    private final QmsNextPeople  people;
    private final RegisterAccess registers;
    private final ApplicationEventPublisher events;

    /** The numbers of these CAPAs; a cancelled one counts as none. */
    public Map<Long, String> numbers(Collection<Long> ids) {
        return repo.findAllById(ids.stream().filter(Objects::nonNull).distinct().toList()).stream()
                .filter(RegisterCapa::live).collect(Collectors.toMap(Capa::getId, Capa::getRecordNumber));
    }

    public String number(Long id) { return id == null ? null : repo.findById(id).filter(RegisterCapa::live).map(Capa::getRecordNumber).orElse(null); }

    /** A CAPA picked from the list must be one that still runs or is done. */
    public void requireLive(Long id) {
        if (number(id) == null) throw AppException.badRequest("Choose an existing CAPA that is not cancelled.");
    }

    public record Person(Long id, String name) {}

    /** Who can fill in and submit a CAPA. */
    @Transactional(readOnly = true)
    public List<Person> people() {
        return people.crew().who(a -> a.has(QmsRecordType.CAPA, QmsAction.CREATE) && a.has(QmsRecordType.CAPA, QmsAction.SUBMIT)).stream()
                .map(u -> new Person(u.getId(), u.getFullName())).sorted(Comparator.comparing(Person::name)).toList();
    }

    /** What the person chooses; {@code assignedToId} fills in the CAPA and submits it. */
    public record Wish(String reason, Long assignedToId) {}

    /** Makes a draft CAPA. Whoever works on the register may raise one, also when somebody else has to fill it in. */
    public CapaResponse raise(String register, Long id, String number, Long already, String product, String batch,
                              String title, String facts, Wish wish, Priority priority) {
        String has = number(already);
        if (has != null) throw AppException.badRequest("This entry already has " + has + ".");
        var me = registers.me();
        Long who = wish == null || wish.assignedToId() == null ? me.getId() : wish.assignedToId();
        if (people().stream().noneMatch(p -> p.id().equals(who))) throw AppException.badRequest("Choose who fills in the CAPA: a person who may create and submit CAPAs.");
        String reason = wish == null ? null : wish.reason();
        CapaRequest r = new CapaRequest();
        String t = "[From " + number + "] " + title;
        r.setTitle(t.length() > 255 ? t.substring(0, 254) + "…" : t);
        // The description is formatted text, and "< 0.5" must stay as written.
        String text = reason == null || reason.isBlank() ? facts : reason.trim() + "\n\n" + facts;
        r.setDescription("<p>" + HtmlUtils.htmlEscape(text, "UTF-8").replace("\n", "<br>") + "</p>");
        r.setProductName(product);
        r.setBatchNumber(batch);
        r.setDepartmentId(me.getDepartmentId());
        r.setDepartment(me.getDepartment());
        r.setPriority(priority);
        r.setCapaOrigin("EXISTING");
        r.setSource(register);
        r.setParentRecordType(register);
        r.setParentRecordId(id);
        r.setParentRecordNumber(number);
        r.setReferenceDocumentNo(number);
        r.setAssignedToId(who);
        CapaResponse made = capas.create(r);
        events.publishEvent(new QmsMails.HandedOver(QmsRecordType.CAPA, made.getId(), who, me.getUsername()));
        return made;
    }

    private static boolean live(Capa c) { return !Boolean.TRUE.equals(c.getIsDeleted()) && c.getStatus() != QmsStatus.CANCELLED; }
}
