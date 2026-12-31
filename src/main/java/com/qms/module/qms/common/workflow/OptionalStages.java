package com.qms.module.qms.common.workflow;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.module.qms.common.entity.QmsRecord;
import org.springframework.beans.BeanWrapperImpl;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.qms.common.enums.QmsStatus.*;

/**
 * Stages a record passes through only when QA switched them on for it
 * ("Site Head Required", "Customer Comment Required"). When the switch is on
 * the record goes there next and cannot skip the stage.
 */
public final class OptionalStages {

    private OptionalStages() {}

    /** @param setting the record's yes/no field that calls for the stage */
    public record OptionalStage(String setting, QmsStatus status) {}

    private static final OptionalStage SITE_HEAD = new OptionalStage("siteHeadRequired", PENDING_SITE_HEAD);
    private static final OptionalStage CUSTOMER  = new OptionalStage("customerCommentRequired", PENDING_CUSTOMER_COMMENT);
    private static final OptionalStage CC_CUSTOMER =
            new OptionalStage("customerCommunicationRequired", PENDING_CUSTOMER_COMMENT);

    private static final Set<QmsStatus> LATER_STAGES = EnumSet.of(PENDING_HEAD_QA, PENDING_ATTACHMENTS,
            PENDING_CLOSURE, PENDING_CLOSURE_HOD, PENDING_VERIFICATION, PENDING_VERIFICATION_REVIEW, PENDING_FINAL_CLOSURE, CLOSED);

    /** The optional stages that can follow {@code from}, in the order they are visited. */
    public static List<OptionalStage> after(QmsRecordType type, QmsStatus from) {
        return switch (type) {
            case CAPA, INCIDENT -> from == PENDING_QA_REVIEW ? List.of(SITE_HEAD) : List.of();
            case DEVIATION -> from == PENDING_RA_REVIEW ? List.of(CUSTOMER, SITE_HEAD)
                            : from == PENDING_CUSTOMER_COMMENT ? List.of(SITE_HEAD) : List.of();
            case CHANGE_CONTROL -> from == PENDING_RA_REVIEW ? List.of(SITE_HEAD, CC_CUSTOMER)
                            : from == PENDING_SITE_HEAD ? List.of(CC_CUSTOMER) : List.of();
            default -> List.of();
        };
    }

    /** The first of these stages that is switched on for the record. */
    static Optional<OptionalStage> required(QmsRecord record, List<OptionalStage> stages) {
        BeanWrapperImpl bean = new BeanWrapperImpl(record);
        return stages.stream()
                .filter(s -> Boolean.TRUE.equals(bean.getPropertyValue(s.setting())))
                .findFirst();
    }

    /** Would moving to {@code to} leave out the {@code required} stage? */
    static boolean skips(List<OptionalStage> stages, OptionalStage required, QmsStatus to) {
        if (to == required.status()) return false;
        return LATER_STAGES.contains(to)
                || stages.subList(stages.indexOf(required) + 1, stages.size()).stream().anyMatch(s -> s.status() == to);
    }
}
