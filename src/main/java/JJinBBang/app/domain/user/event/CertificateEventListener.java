package JJinBBang.app.domain.user.event;

import JJinBBang.app.domain.common.entity.Universities;
import JJinBBang.app.domain.common.repository.UniversitiesRepository;
import JJinBBang.app.domain.user.repository.UsersRepository;
import JJinBBang.app.global.common.enums.VerificationStatus;
import JJinBBang.app.global.ocr.dto.response.OcrResult;
import JJinBBang.app.global.ocr.service.OcrService;
import JJinBBang.app.global.openai.service.OpenaiVerificationService;
import JJinBBang.app.global.slack.service.SlackService;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
@Slf4j
public class CertificateEventListener {

    private final TransactionTemplate transactions;
    private final SlackService slackService;
    private final OcrService ocrService;
    private final UniversitiesRepository universitiesRepository;
    private final UsersRepository usersRepository;
    private final OpenaiVerificationService openaiVerificationService;

    private List<Universities> universityCache;

    private static final double CONFIDENCE_THRESHOLD = 0.9; // 신뢰도 기준값
    private static final String[] ADMISSION_KEYWORDS = {"합격", "입학", "admission"};
    private static final String[] AUTHORITY_KEYWORDS = {"총장", "학장", "처장", "직인"};

    @PostConstruct
    public void initUniversityCache() {
        this.universityCache = universitiesRepository.findAll();
        this.universityCache.sort(Comparator.comparing((Universities u) -> u.getUniversityName().length()).reversed());
    }

    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT) // 트랜잭선 커밋 후 실행
    public void handleCertificateVerificationEvent(CertificateUploadEvent event) {
        Universities university = null;
        boolean verified = false;
        try {
            OcrResult result = ocrService.extractTextFromGoogleDrive(event.fileLink(), event.fileName());
            String text = result.text().replaceAll("\\s+", "").toLowerCase();
            university = findUniversityFromTextInMemory(text).orElse(null);
            verified = university != null
                    && performOcrResultVerification(text, event.fileLink(), result.confidence());
        } catch (Exception ex) {
            // OCR 장애 시에도 수동 심사가 가능하도록 PENDING을 유지한다.
            log.warn("합격증명서 자동 검증 실패, 수동 심사 요청 ({})", ex.getClass().getSimpleName());
        }
        finishReview(event, university, verified);
    }

    private void finishReview(CertificateUploadEvent event, Universities university, boolean verified) {
        // 느린 외부 호출은 잠금 밖에서 처리하고, 더 최근 신청이 있으면 이전 결과를 버린다.
        Boolean notify = transactions.execute(status -> {
            var user = usersRepository.lockActiveUser(event.userId())
                    .filter(u -> u.isPendingCertificate(event.uploadedAt())).orElse(null);
            if (user == null) return false;
            if (university != null) user.updateUniversity(university);
            if (verified) user.updateVerificationStatus(VerificationStatus.NEW_STUDENT_VERIFIED);
            return !verified;
        });
        if (Boolean.TRUE.equals(notify)) slackService.sendVerifyMessage(event, university == null);
    }

    private Optional<Universities> findUniversityFromTextInMemory(String text) {
        return universityCache.stream()
                .filter(univ -> text.contains(univ.getUniversityName()))
                .findFirst();
    }


    private boolean performOcrResultVerification(String text, String fileLink, double confidence) {
        if (text == null || text.isBlank()) return false;

        // 1) 신뢰도 검사 (OCR 품질 검증)
        if (confidence < CONFIDENCE_THRESHOLD) {
            log.warn("검증 실패 [1/4]: 추출된 내용의 신뢰도 낮음 ({})", confidence);
            return false;
        }

        // 2) 키워드 검사 (합격이나 입학에 관련된 서류인가?)
        if (!hasKeyword(text, ADMISSION_KEYWORDS)) {
            log.warn("검증 실패 [2/4]: 합격 관련 키워드가 존재하지 않음");
            return false;
        }

        // 3) 공문서 검사 (총장 혹은 입학처장 등으로 부터 발급된 서류인가?
        if (!hasKeyword(text, AUTHORITY_KEYWORDS)) {
            log.warn("검증 실패 [3/4]: 발급 주체가 존재하지 않음");
            return false;
        }

        // 4) OPENAI 문서 신뢰도 점검
        boolean isAiVerified = openaiVerificationService.verifyCertificatesImage(fileLink);
        if (!isAiVerified) {
            log.warn("검증 실패 [4/4]: LLM이 비정상 문서로 판정함");
            return false;
        }

        log.info("🔎 검증 통과!");
        log.info("OCR 신뢰도: {}", confidence);
        return true;
    }

    // 키워드 검사
    private boolean hasKeyword(String text, String[] keywords) {
        for (String k : keywords) {
            if (text.contains(k)) return true;
        }
        return false;
    }
}