package JJinBBang.app.global.slack;

import JJinBBang.app.domain.user.event.CertificateUploadEvent;
import JJinBBang.app.global.slack.properties.SlackProperties;
import JJinBBang.app.global.slack.service.impl.SlackServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.slack.api.methods.MethodsClient;
import com.slack.api.methods.request.chat.ChatPostMessageRequest;
import com.slack.api.methods.response.chat.ChatPostMessageResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class SlackDeliveryTest {
    private final SlackProperties config = new SlackProperties();
    private final MethodsClient client = mock(MethodsClient.class);
    private final RestTemplate rest = new RestTemplate();
    private final ObjectMapper mapper = new ObjectMapper();
    private final SlackServiceImpl sender = new SlackServiceImpl(config, rest, mapper, client);

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void certificateUsesOnlyTheConfiguredBotChannel(boolean input) throws Exception {
        config.setVerificationChannel("C1");
        var server = MockRestServiceServer.bindTo(rest).build();
        var response = new ChatPostMessageResponse();
        response.setOk(true);
        when(client.chatPostMessage(any(ChatPostMessageRequest.class))).thenReturn(response);
        var time = LocalDateTime.parse("2026-01-01T09:00:00.123456");
        sender.sendVerifyMessage(new CertificateUploadEvent(7L, time, "https://example.org/file", "file"), input);
        var arg = ArgumentCaptor.forClass(ChatPostMessageRequest.class);
        verify(client).chatPostMessage(arg.capture());
        var request = arg.getValue();
        assertEquals("C1", request.getChannel());
        assertFalse(request.getText().contains("example.org"));
        var blocks = mapper.readTree(request.getBlocksAsString());
        assertEquals(input ? 3 : 2, blocks.size());
        var buttons = blocks.get(blocks.size() - 1).path("elements");
        assertEquals(input ? SlackActions.APPROVE_WITH_INPUT : SlackActions.APPROVE,
                buttons.get(0).path("action_id").asText());
        assertEquals(SlackActions.REJECT, buttons.get(1).path("action_id").asText());
        for (var button : buttons) assertEquals("7:" + time, button.path("value").asText());
        server.verify();
    }

    @Test
    void opinionRemainsPrivateAndCannotPingTheChannel() {
        var server = MockRestServiceServer.bindTo(rest).build();
        String destination = "https://example.org/private";
        config.getWebhook().setOpinionUrl(destination);
        server.expect(requestTo(destination))
                .andExpect(jsonPath("$.blocks[0].text.type").value("plain_text")).andRespond(withSuccess());
        sender.sendOpinionMessage(7L, "<!channel>");
        server.verify();
        verifyNoInteractions(client);
    }
}
