package JJinBBang.app.global.slack;

import JJinBBang.app.global.slack.service.SlackRequestVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SlackControllerTest {

    private final SlackActions actions = mock(SlackActions.class);
    private final SlackRequestVerifier slackRequestVerifier = mock(SlackRequestVerifier.class);
    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new SlackController(actions, slackRequestVerifier))
            .build();

    @Test
    void handleInteraction_acknowledgesValidForm() throws Exception {
        String payload = "{\"type\":\"block_actions\"}";
        String body = "payload=%7B%22type%22%3A%22block_actions%22%7D";
        when(slackRequestVerifier.isValid("1234567890", "v0=signature", body)).thenReturn(true);

        mockMvc.perform(post("/slack/actions")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .header("X-Slack-Request-Timestamp", "1234567890")
                        .header("X-Slack-Signature", "v0=signature")
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(content().string(""));
        verify(actions).handle(payload);
    }

    @Test
    void handleInteraction_rejectsInvalidSlackSignature() throws Exception {
        String body = "payload=%7B%22type%22%3A%22block_actions%22%7D";

        when(slackRequestVerifier.isValid("1234567890", "v0=invalid", body)).thenReturn(false);

        mockMvc.perform(post("/slack/actions")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .header("X-Slack-Request-Timestamp", "1234567890")
                        .header("X-Slack-Signature", "v0=invalid")
                        .content(body))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(actions);
    }

    @Test
    void handleInteraction_rejectsMissingPayload() throws Exception {
        String body = "not_payload=value";

        when(slackRequestVerifier.isValid("1234567890", "v0=signature", body)).thenReturn(true);

        mockMvc.perform(post("/slack/actions")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .header("X-Slack-Request-Timestamp", "1234567890")
                        .header("X-Slack-Signature", "v0=signature")
                        .content(body))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(actions);
    }
}
