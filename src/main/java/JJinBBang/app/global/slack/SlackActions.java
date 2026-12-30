package JJinBBang.app.global.slack;

import JJinBBang.app.global.slack.properties.SlackProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class SlackActions {
    public static final String APPROVE = "approve_student_verification";
    public static final String APPROVE_WITH_INPUT = "approve_student_verification_with_input";
    public static final String REJECT = "reject_student_verification";
    static final Set<String> DECISIONS = Set.of(APPROVE, APPROVE_WITH_INPUT, REJECT);

    private final ObjectMapper mapper;
    private final SlackProperties settings;
    private final SlackReviewService reviews;

    public void handle(String payload) {
        JsonNode root;
        try {
            root = mapper.readTree(payload);
        } catch (JsonProcessingException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        JsonNode actions = root.path("actions");
        if (!"block_actions".equals(root.path("type").asText()) || !actions.isArray() || actions.size() != 1
                || !matches(root.at("/team/id"), settings.getTeamId())
                || !matches(root.path("api_app_id"), settings.getAppId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        JsonNode action = actions.get(0);
        String id = action.path("action_id").asText();
        JsonNode channel = root.at("/channel/id");
        // 링크 이동은 Slack 클라이언트가 처리한다.
        if ("blog_open_primary".equals(id) && matches(channel, settings.getBlogChannel())) return;

        String reviewer = root.at("/user/id").asText("");
        if (!DECISIONS.contains(id) || !matches(channel, settings.getVerificationChannel())
                || reviewer.isBlank() || !settings.getReviewers().contains(reviewer)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        String ts = root.at("/message/ts").asText("");
        String[] key = action.path("value").asText("").split(":", 2);
        if (ts.isBlank() || key.length != 2 || !key[0].matches("[1-9][0-9]*")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
        String school = root.at("/state/values/input_university_block/university_name/value").asText("").trim();
        try {
            // 전환 전 접수된 대기 건에는 업로드 시각이 기록되지 않았다.
            LocalDateTime uploadedAt = "undated".equals(key[1]) ? null : LocalDateTime.parse(key[1]);
            reviews.decide(Long.parseLong(key[0]), uploadedAt, id, school, reviewer, ts);
        } catch (DateTimeParseException | NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        }
    }

    private boolean matches(JsonNode field, String expected) {
        return expected != null && !expected.isBlank() && expected.equals(field.textValue());
    }
}
