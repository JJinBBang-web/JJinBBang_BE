package JJinBBang.app.global.slack;

import JJinBBang.app.domain.common.repository.UniversitiesRepository;
import JJinBBang.app.domain.user.controller.AdminUserController;
import JJinBBang.app.domain.user.repository.UsersRepository;
import JJinBBang.app.domain.user.service.CertificateService;
import JJinBBang.app.domain.user.service.UsersService;
import JJinBBang.app.global.config.HttpConfig;
import JJinBBang.app.global.slack.properties.SlackProperties;
import JJinBBang.app.global.slack.service.impl.SlackRequestVerifierImpl;
import JJinBBang.app.global.slack.service.impl.SlackServiceImpl;
import com.slack.api.methods.MethodsClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.HttpEncodingAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

// MockMvc와 달리 내장 Tomcat에서 실제 폼 디코딩 및 서명 검증을 거친다.
@SpringBootTest(classes = SlackInteractionHttpTest.Web.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.config.name=slack-http-test", "server.address=127.0.0.1"})
class SlackInteractionHttpTest {
    private static final String PATH = "/api/admin/slack/verification";
    private static final String TEST_KEY = "local-integration-test";

    @Configuration
    @EnableWebSecurity
    @ImportAutoConfiguration({ServletWebServerFactoryAutoConfiguration.class, WebMvcAutoConfiguration.class,
            HttpEncodingAutoConfiguration.class, DispatcherServletAutoConfiguration.class,
            JacksonAutoConfiguration.class, HttpMessageConvertersAutoConfiguration.class})
    @Import({AdminUserController.class, SlackRequestVerifierImpl.class, SlackServiceImpl.class, HttpConfig.class})
    static class Web {
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean
        SlackProperties properties() {
            var props = new SlackProperties();
            props.getSecurity().setSigningSecret(TEST_KEY);
            return props;
        }

        @Bean
        SecurityFilterChain chain(HttpSecurity http) throws Exception {
            return http.csrf(c -> c.disable()).authorizeHttpRequests(a -> a.requestMatchers(PATH).permitAll()
                    .anyRequest().denyAll()).build();
        }
    }

    @LocalServerPort int port;
    @MockitoBean UsersService users;
    @MockitoBean UniversitiesRepository universities;
    @MockitoBean UsersRepository repository;
    @MockitoBean CertificateService certificates;
    @MockitoBean MethodsClient slack;

    @ParameterizedTest
    @CsvSource({"+,approve,NEW_STUDENT_VERIFIED", "%20,approve,NEW_STUDENT_VERIFIED", "%20,reject,REJECTED"})
    void appliesSignedActionOnce(String space, String action, String status) throws Exception {
        String form = form(action).replace("+", space);
        assertEquals(200, post(form, form));
        verify(certificates).updateVerificationStatusByCertificate(7L, status, null, null);
    }

    @Test
    void rejectsReencodedBodyEvenIfItDecodesToTheSameJson() throws Exception {
        String original = form("approve");
        assertEquals(401, post(original.replace("+", "%20"), original));
        verifyNoInteractions(certificates, slack);
    }

    @Test
    void rejectsOversizedForm() throws Exception {
        assertEquals(413, post("x".repeat(2 * 1024 * 1024 + 1), ""));
        verifyNoInteractions(certificates, slack);
    }

    private String form(String action) {
        String payload = """
                {"type":"block_actions","actions":[{"action_id":"%s_student_verification","value":"7"}],
                 "channel":{"id":"C1"},"user":{"id":"U1"},"message":{"ts":"1.2","text":"인증 + 확인 & 승인"}}
                """.formatted(action).strip();
        return "payload=" + URLEncoder.encode(payload, UTF_8);
    }

    private int post(String body, String signedBody) throws Exception {
        String time = Long.toString(Instant.now().getEpochSecond());
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(TEST_KEY.getBytes(UTF_8), "HmacSHA256"));
        String signature = "v0=" + HexFormat.of().formatHex(mac.doFinal(("v0:" + time + ":" + signedBody).getBytes(UTF_8)));
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + PATH))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("X-Slack-Request-Timestamp", time)
                .header("X-Slack-Signature", signature)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
