package JJinBBang.app.global.slack.service.impl;

import JJinBBang.app.domain.user.event.CertificateUploadEvent;
import JJinBBang.app.global.slack.enums.SlackNotificationType;
import JJinBBang.app.global.slack.properties.SlackProperties;
import JJinBBang.app.global.slack.service.SlackService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.slack.api.methods.MethodsClient;
import com.slack.api.methods.SlackApiException;
import com.slack.api.methods.request.chat.ChatPostMessageRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.util.*;

import static JJinBBang.app.global.slack.SlackActions.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class SlackServiceImpl implements SlackService {
    private final SlackProperties slackProperties;
    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final MethodsClient methodsClient;

    @Override
    public void sendVerifyMessage(CertificateUploadEvent upload, boolean needsInput) {
        List<Map<String, Object>> blocks = new ArrayList<>();
        blocks.add(createTextBlockByTypes(SlackNotificationType.CERTIFICATE, upload.userId(), upload.fileLink()));
        if (needsInput) blocks.add(createInputBlock());
        String key = upload.userId() + ":" + Objects.toString(upload.uploadedAt(), "undated");
        blocks.add(createActionBlock(key, needsInput ? APPROVE_WITH_INPUT : APPROVE));

        try {
            var request = ChatPostMessageRequest.builder()
                    .channel(slackProperties.getVerificationChannel())
                    .text("합격증명서 검토가 필요합니다." + (needsInput ? " 대학교 이름을 입력해 주세요." : ""))
                    .blocksAsString(objectMapper.writeValueAsString(blocks))
                    .unfurlLinks(false).unfurlMedia(false).build();
            var result = methodsClient.chatPostMessage(request);
            if (!result.isOk()) log.error("Slack 인증 요청 전송 실패 ({})", result.getError());
        } catch (IOException | SlackApiException ex) {
            log.error("Slack 인증 요청 전송 결과 확인 불가 ({})", ex.getClass().getSimpleName());
        }
    }

    // 텍스트 섹션 생성하기
    private Map<String, Object> createTextBlock(String content) {
        Map<String, Object> text = new HashMap<>();
        text.put("type", "mrkdwn");
        text.put("text", content);

        Map<String, Object> section = new HashMap<>();
        section.put("type", "section");
        section.put("text", text);

        return section;
    }

    private Map<String, Object> createTextBlockByTypes(SlackNotificationType type, Long userId, String data) {
        String formattedMessage = type.format(userId, data);
        return createTextBlock(formattedMessage);
    }

    // 의사 버튼 섹션 생성하기 (승인/반려)
    private Map<String, Object> createActionBlock(String key, String approveType) {
        Map<String, Object> actions = new HashMap<>();
        actions.put("type", "actions");

        List<Map<String, Object>> elements = new ArrayList<>();

        elements.add(createButton("승인", "primary", approveType, key));
        elements.add(createButton("반려", "danger", REJECT, key));

        actions.put("elements", elements);
        return actions;
    }

    // input block 생성하기
    private Map<String, Object> createInputBlock() {
        Map<String, Object> inputBlock = new HashMap<>();
        inputBlock.put("type", "input");
        inputBlock.put("block_id", "input_university_block");
        inputBlock.put("label", Map.of("type", "plain_text", "text", "대학교 이름 입력"));

        Map<String, Object> element = new HashMap<>();
        element.put("type", "plain_text_input");
        element.put("action_id", "university_name");
        element.put("placeholder", Map.of("type", "plain_text", "text", "정확한 대학교 이름을 입력해주세요."));

        inputBlock.put("element", element);
        return inputBlock;
    }

    // 버튼 생성하기
    private Map<String, Object> createButton(String text, String style, String actionId, String value) {
        Map<String, Object> button = new HashMap<>();
        button.put("type", "button");
        button.put("text", Map.of("type", "plain_text", "text", text));
        button.put("style", style);
        button.put("action_id", actionId);
        button.put("value", value);

        return button;
    }

    @Override
    public void sendOpinionMessage(Long userId, String opinion) {
        // 문의 전용 비공개 채널의 웹훅은 인증 채널과 분리한다.
        String content = SlackNotificationType.OPINION.format(userId, opinion);
        var section = Map.of("type", "section", "text", Map.of("type", "plain_text", "text", content));
        var message = Map.of("text", "유저 문의 및 신고가 접수되었습니다!", "blocks", List.of(section));
        try {
            restTemplate.postForEntity(slackProperties.getWebhook().getOpinionUrl(), message, String.class);
        } catch (RestClientException ex) {
            log.error("Slack 문의 전송 결과 확인 불가 ({})", ex.getClass().getSimpleName());
        }
    }
}
