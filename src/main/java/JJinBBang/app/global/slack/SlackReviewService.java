package JJinBBang.app.global.slack;

import JJinBBang.app.domain.common.repository.UniversitiesRepository;
import JJinBBang.app.domain.user.repository.UsersRepository;
import JJinBBang.app.global.common.enums.VerificationStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class SlackReviewService {
    private final UsersRepository users;
    private final UniversitiesRepository universities;
    private final ApplicationEventPublisher events;

    public record Feedback(String reviewer, String ts, String text, boolean replace) {}

    @Transactional(timeout = 2)
    public void decide(long userId, LocalDateTime uploadedAt, String action, String school, String reviewer, String ts) {
        if (!SlackActions.DECISIONS.contains(action)) throw new IllegalArgumentException("Unknown review action");
        var user = users.lockActiveUser(userId).filter(u -> u.isPendingCertificate(uploadedAt)).orElse(null);
        if (user == null) {
            events.publishEvent(new Feedback(reviewer, ts, "이미 처리됐거나 새 신청으로 대체된 요청입니다.", false));
            return;
        }
        if (SlackActions.APPROVE_WITH_INPUT.equals(action)) {
            var university = school.isBlank() ? null : universities.findByUniversityName(school).orElse(null);
            if (university == null) {
                events.publishEvent(new Feedback(reviewer, ts, "등록된 대학교 이름을 정확히 입력해 주세요.", false));
                return;
            }
            user.updateUniversity(university);
        } else if (SlackActions.APPROVE.equals(action) && user.getUniversity() == null) {
            events.publishEvent(new Feedback(reviewer, ts, "학교 정보가 없어 승인할 수 없습니다.", false));
            return;
        }
        boolean reject = SlackActions.REJECT.equals(action);
        user.updateVerificationStatus(reject ? VerificationStatus.REJECTED : VerificationStatus.NEW_STUDENT_VERIFIED);
        String text = "회원 " + userId + "의 합격증명서를 <@" + reviewer + "> 님이 "
                + (reject ? "반려" : "승인") + "했습니다.";
        events.publishEvent(new Feedback(reviewer, ts, text, true));
    }
}
