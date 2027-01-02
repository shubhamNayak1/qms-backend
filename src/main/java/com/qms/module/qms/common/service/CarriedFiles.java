package com.qms.module.qms.common.service;

import com.qms.module.audit.entity.RecordChangeLog;
import com.qms.module.audit.service.RecordChangeLogService;
import com.qms.module.qms.common.entity.QmsRecord;
import com.qms.module.qms.common.repository.QmsRecordAttachmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/** Takes the files of a record along to the record that is raised from it. */
@Component
@RequiredArgsConstructor
public class CarriedFiles {

    private final QmsRecordAttachmentRepository files;
    private final RecordChangeLogService        changeLog;

    /** Safe to call again: only files that did not come along yet are copied. */
    public void take(QmsRecord from, QmsRecord to) {
        String type = to.getRecordType().name(), number = from.getRecordNumber();
        int gone = files.withdrawCopies(to.getRecordType(), to.getId(), number, LocalDateTime.now());
        if (gone > 0) log(type, to, gone + " file(s) of the record chosen before", null);
        for (var f : files.findAllByRecordTypeAndRecordIdAndIsDeletedFalseOrderByUploadedAtAsc(from.getRecordType(), from.getId())) {
            if (files.copy(f.getId(), type, to.getId(), number) > 0) log(type, to, null, f.getFileName() + " (from " + number + ")");
        }
    }

    private void log(String type, QmsRecord r, String before, String after) {
        changeLog.logOne(type, r.getId(), r.getRecordNumber(), "attachment", "Attachment", before, after, RecordChangeLog.ChangeKind.ATTACHMENT, null, null);
    }
}
