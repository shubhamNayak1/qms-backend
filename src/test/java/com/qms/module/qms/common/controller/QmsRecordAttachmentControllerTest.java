package com.qms.module.qms.common.controller;

import com.qms.common.enums.QmsRecordType;
import com.qms.common.enums.QmsStatus;
import com.qms.common.exception.AppException;
import com.qms.module.audit.entity.RecordChangeLog;
import com.qms.module.audit.service.RecordChangeLogService;
import com.qms.module.org.service.OrgSecurityService;
import com.qms.module.qms.capa.entity.Capa;
import com.qms.module.qms.common.access.QmsAccess;
import com.qms.module.qms.common.entity.QmsRecordAttachment;
import com.qms.module.qms.common.repository.QmsRecordAttachmentRepository;
import com.qms.module.qms.common.service.QmsRecordGuard;
import com.qms.module.qms.common.service.QmsRecordLookupService;
import com.qms.module.reports.subscription.entity.ReportSubscriptionRun;
import jakarta.persistence.Lob;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;

import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Which files a QMS record takes, and when. */
class QmsRecordAttachmentControllerTest {

    private final QmsRecordAttachmentRepository repository = mock(QmsRecordAttachmentRepository.class);
    private final OrgSecurityService org = mock(OrgSecurityService.class);
    private final QmsAccess access = mock(QmsAccess.class);
    private final QmsRecordLookupService records = mock(QmsRecordLookupService.class);
    private final RecordChangeLogService changeLog = mock(RecordChangeLogService.class);
    private final QmsRecordAttachmentController controller = new QmsRecordAttachmentController(
            repository, org, access, records, mock(QmsRecordGuard.class), changeLog);
    private final Capa capa = new Capa();

    @BeforeEach
    void setUp() {
        capa.setRecordNumber("CAPA-1");
        capa.setStatus(QmsStatus.PENDING_HOD);
        when(records.findByTypeAndId(QmsRecordType.CAPA, 1L)).thenReturn(capa);
        when(org.currentUser()).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    private void upload(String name, String type, String id) {
        controller.upload(new MockMultipartFile("file", name, "application/pdf", new byte[]{1, 2}), type, id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"report.pdf", "SCAN.JPG", "टेस्ट.docx", "C:\\files\\data.xlsx"})
    void savesAnAllowedFileAndWritesItToTheRecordHistory(String name) {
        upload(name, "CAPA", "1");
        verify(repository).save(any(QmsRecordAttachment.class));
        verify(changeLog).logOne(eq("CAPA"), eq(1L), eq("CAPA-1"), any(), any(), isNull(),
                eq(name.substring(name.lastIndexOf('\\') + 1)), eq(RecordChangeLog.ChangeKind.ATTACHMENT), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"tool.exe", "page.html", "report.pdf.js", "pdf", "report."})
    void refusesOtherFileTypes(String name) {
        assertThatThrownBy(() -> upload(name, "CAPA", "1")).isInstanceOf(AppException.class)
                .hasMessageContaining("can't be attached");
        verify(repository, never()).save(any());
    }

    @Test
    void refusesAFileWithoutARecord() {
        assertThatThrownBy(() -> upload("a.pdf", null, null)).hasMessageContaining("Save the record first");
    }

    @ParameterizedTest
    @EnumSource(value = QmsStatus.class, names = {"CLOSED", "CANCELLED", "DEVIATION_SPAWNED", "EFFECTIVENESS_VERIFIED"})
    void refusesFilesOnAFinishedRecord(QmsStatus status) {
        capa.setStatus(status);
        assertThatThrownBy(() -> upload("a.pdf", "CAPA", "1")).hasMessageContaining("finished");
        verify(repository, never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(value = QmsStatus.class, names = {"EFFECTIVENESS_PENDING", "EFFECTIVENESS_REVIEW"})
    void takesEvidenceWhileEffectivenessIsChecked(QmsStatus status) {
        capa.setStatus(status);
        upload("a.pdf", "CAPA", "1");
        verify(repository).save(any());
    }

    /** @Lob on a byte[] writes a large-object id, which PostgreSQL refuses for a BYTEA column. */
    @Test
    void fileColumnsAreNotLargeObjects() throws Exception {
        assertThat(QmsRecordAttachment.class.getDeclaredField("data").isAnnotationPresent(Lob.class)).isFalse();
        assertThat(ReportSubscriptionRun.class.getDeclaredField("body").isAnnotationPresent(Lob.class)).isFalse();
    }
}
