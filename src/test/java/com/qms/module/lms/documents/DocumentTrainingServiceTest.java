package com.qms.module.lms.documents;

import com.qms.module.dms.entity.Document;
import com.qms.module.dms.repository.DocumentRepository;
import com.qms.module.dms.service.DocumentAccessService;
import com.qms.module.lms.entity.*;
import com.qms.module.lms.enums.EnrollmentStatus;
import com.qms.module.lms.enums.ProgramStatus;
import com.qms.module.lms.repository.EnrollmentRepository;
import com.qms.module.lms.repository.TrainingProgramRepository;
import com.qms.module.user.entity.User;
import com.qms.module.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DocumentTrainingServiceTest {

    private final TrainingProgramRepository programs = mock(TrainingProgramRepository.class);
    private final EnrollmentRepository enrollments = mock(EnrollmentRepository.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final DocumentTrainingService service = new DocumentTrainingService(programs, enrollments, documents, mock(DocumentAccessService.class), users);
    private final ProgramDocumentLink link = ProgramDocumentLink.builder().dmsDocumentId(1L).dmsDocNumber("DOC-1").dmsDocVersion("1.0").triggerReviewOnUpdate(true).build();
    private TrainingProgram course;

    @BeforeEach
    void setUp() {
        course = TrainingProgram.builder().code("C1").status(ProgramStatus.ACTIVE).completionDeadlineDays(10).build();
        course.setContents(new ArrayList<>());
        course.setDocumentLinks(new ArrayList<>(List.of(link)));
        when(programs.findById(5L)).thenReturn(Optional.of(course));
        Document v2 = Document.builder().docNumber("DOC-1").version("2.0").title("New").build();
        v2.setId(2L);
        when(documents.findById(2L)).thenReturn(Optional.of(v2));
        when(enrollments.findLatestCompleted(5L)).thenReturn(List.of(done(7L), done(8L)));
        when(users.findById(7L)).thenReturn(Optional.of(User.builder().isActive(true).build()));
        when(users.findById(8L)).thenReturn(Optional.of(User.builder().isActive(false).build()));
    }

    @Test
    void trainsActivePeopleAgain() {
        service.newVersion(5L, 2L);
        assertThat(link.getDmsDocVersion()).isEqualTo("2.0");
        ArgumentCaptor<Enrollment> e = ArgumentCaptor.forClass(Enrollment.class);
        verify(enrollments, times(1)).save(e.capture());
        assertThat(e.getValue().getUserId()).isEqualTo(7L);
        assertThat(e.getValue().getStatus()).isEqualTo(EnrollmentStatus.ALLOCATED);
        assertThat(e.getValue().getDueDate()).isNotNull();
    }

    @Test
    void onlyPointsToTheNewVersionWhenSwitchedOffOrNotActive() {
        link.setTriggerReviewOnUpdate(false);
        service.newVersion(5L, 2L);
        link.setTriggerReviewOnUpdate(true);
        course.setStatus(ProgramStatus.PLANNED);
        service.newVersion(5L, 2L);
        assertThat(link.getDmsDocumentId()).isEqualTo(2L);
        verify(enrollments, never()).save(any());
    }

    private static Enrollment done(Long user) { return Enrollment.builder().userId(user).status(EnrollmentStatus.COMPLETED).build(); }
}
