package JJinBBang.app.global.slack;

import JJinBBang.app.global.slack.SlackReviewService.Feedback;
import JJinBBang.app.global.slack.properties.SlackProperties;
import com.slack.api.methods.MethodsClient;
import com.slack.api.methods.SlackApiException;
import com.slack.api.methods.request.chat.ChatPostEphemeralRequest;
import com.slack.api.methods.request.chat.ChatUpdateRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.io.IOException;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class SlackFeedbackListener {
    private final SlackProperties slackProperties;
    private final MethodsClient methodsClient;

    // 응답 지연이나 Slack 장애가 이미 완료된 심사에 영향을 주지 않도록 커밋 후 전송한다.
    @Async("taskExecutor")
    @TransactionalEventListener
    public void sendFeedback(Feedback feedback) {
        String channel = slackProperties.getVerificationChannel();
        try {
            if (feedback.replace()) {
                var result = methodsClient.chatUpdate(ChatUpdateRequest.builder()
                        .channel(channel).ts(feedback.ts()).text(feedback.text()).blocks(List.of()).build());
                if (!result.isOk()) log.error("Slack 심사 결과 갱신 실패 ({})", result.getError());
            } else {
                var result = methodsClient.chatPostEphemeral(ChatPostEphemeralRequest.builder()
                        .channel(channel).user(feedback.reviewer()).text(feedback.text()).build());
                if (!result.isOk()) log.error("Slack 심사 안내 실패 ({})", result.getError());
            }
        } catch (IOException | SlackApiException ex) {
            log.error("Slack 심사 결과 전송 확인 불가 ({})", ex.getClass().getSimpleName());
        }
    }
}
