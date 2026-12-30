package JJinBBang.app.domain.user.event;

import JJinBBang.app.domain.common.entity.Universities;
import JJinBBang.app.domain.common.repository.UniversitiesRepository;
import JJinBBang.app.domain.user.entity.Users;
import JJinBBang.app.domain.user.repository.UsersRepository;
import JJinBBang.app.global.common.enums.VerificationStatus;
import JJinBBang.app.global.ocr.dto.response.OcrResult;
import JJinBBang.app.global.ocr.service.OcrService;
import JJinBBang.app.global.openai.service.OpenaiVerificationService;
import JJinBBang.app.global.slack.service.SlackService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CertificateEventListenerTest {
    private final SlackService slack = mock(SlackService.class);
    private final OcrService ocr = mock(OcrService.class);
    private final UniversitiesRepository schools = mock(UniversitiesRepository.class);
    private final UsersRepository users = mock(UsersRepository.class);
    private final OpenaiVerificationService ai = mock(OpenaiVerificationService.class);
    private final CertificateEventListener listener = new CertificateEventListener(
            new TransactionTemplate(mock(PlatformTransactionManager.class)), slack, ocr, schools, users, ai);
    private final Users user = Users.builder().build();
    private final Universities school = mock(Universities.class);
    private final CertificateUploadEvent upload = new CertificateUploadEvent(
            1L, LocalDateTime.of(2026, 1, 1, 12, 0), "test-link", "test-file");

    @BeforeEach
    void setup() {
        user.startCertificateReview(upload.uploadedAt());
        when(users.lockActiveUser(1L)).thenReturn(Optional.of(user));
        when(school.getUniversityName()).thenReturn("테스트대학교");
        when(schools.findAll()).thenReturn(new ArrayList<>(List.of(school)));
        listener.initUniversityCache();
        when(ocr.extractTextFromGoogleDrive("test-link", "test-file"))
                .thenReturn(new OcrResult("테스트대학교 합격 총장", 1.0));
        when(ai.verifyCertificatesImage("test-link")).thenReturn(true);
    }

    @Test
    void successDoesNotSendManualRequest() {
        listener.handleCertificateVerificationEvent(upload);
        assertSame(school, user.getUniversity());
        assertEquals(VerificationStatus.NEW_STUDENT_VERIFIED, user.getVerificationStatus());
        verifyNoInteractions(slack);
    }

    @Test
    void lateOcrCannotOverwriteNewRequest() {
        user.startCertificateReview(upload.uploadedAt().plusSeconds(1));
        listener.handleCertificateVerificationEvent(upload);
        assertNull(user.getUniversity());
        assertEquals(VerificationStatus.PENDING, user.getVerificationStatus());
        verifyNoInteractions(slack);
    }

    @Test
    void ocrFailureKeepsReviewPendingAndAsksForSchool() {
        when(ocr.extractTextFromGoogleDrive("test-link", "test-file")).thenThrow(new IllegalStateException());
        listener.handleCertificateVerificationEvent(upload);
        assertEquals(VerificationStatus.PENDING, user.getVerificationStatus());
        verify(slack).sendVerifyMessage(upload, true);
    }

    @Test
    void failedAutomaticReviewKeepsDetectedSchool() {
        when(ai.verifyCertificatesImage("test-link")).thenReturn(false);
        listener.handleCertificateVerificationEvent(upload);
        assertSame(school, user.getUniversity());
        assertEquals(VerificationStatus.PENDING, user.getVerificationStatus());
        verify(slack).sendVerifyMessage(upload, false);
    }
}
