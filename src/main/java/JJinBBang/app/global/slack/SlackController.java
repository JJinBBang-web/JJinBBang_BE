package JJinBBang.app.global.slack;

import JJinBBang.app.global.slack.service.SlackRequestVerifier;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

@RestController
@RequiredArgsConstructor
public class SlackController {

    private static final int MAX_SLACK_FORM_BYTES = 2 * 1024 * 1024;

    private final SlackActions actions;
    private final SlackRequestVerifier slackRequestVerifier;

    @PostMapping(
            value = "/slack/actions",
            consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE
    )
    public ResponseEntity<Void> handleInteraction(
            HttpServletRequest request,
            @RequestHeader(value = "X-Slack-Request-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Slack-Signature", required = false) String signature
    ) throws IOException {
        // Spring MVC는 폼 본문을 재인코딩할 수 있다. Slack 서명은 전송된 원문으로 검증한다.
        byte[] raw = request.getInputStream().readNBytes(MAX_SLACK_FORM_BYTES + 1);
        if (raw.length > MAX_SLACK_FORM_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        }
        String body = new String(raw, StandardCharsets.UTF_8);
        if (!slackRequestVerifier.isValid(timestamp, signature, body)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Slack signature");
        }

        String payload;
        try {
            payload = extractPayload(body);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Slack payload");
        }
        actions.handle(payload);
        return ResponseEntity.ok().build();
    }

    private String extractPayload(String body) {
        for (String pair : body.split("&")) {
            int separatorIndex = pair.indexOf('=');
            if (separatorIndex < 0) {
                continue;
            }

            String key = URLDecoder.decode(pair.substring(0, separatorIndex), StandardCharsets.UTF_8);
            if ("payload".equals(key)) {
                return URLDecoder.decode(pair.substring(separatorIndex + 1), StandardCharsets.UTF_8);
            }
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing Slack payload");
    }
}
