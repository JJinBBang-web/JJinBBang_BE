package JJinBBang.app.global.slack;

import JJinBBang.app.domain.common.entity.Universities;
import JJinBBang.app.domain.common.repository.UniversitiesRepository;
import JJinBBang.app.domain.user.entity.Users;
import JJinBBang.app.domain.user.repository.UsersRepository;
import JJinBBang.app.global.common.enums.VerificationStatus;
import JJinBBang.app.global.config.HttpConfig;
import JJinBBang.app.global.slack.properties.SlackProperties;
import JJinBBang.app.global.slack.service.impl.SlackRequestVerifierImpl;
import JJinBBang.app.global.slack.service.impl.SlackServiceImpl;
import com.slack.api.methods.MethodsClient;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

// MockMvc와 달리 내장 Tomcat에서 실제 폼 디코딩 및 서명 검증을 거친다.
@SpringBootTest(classes = SlackInteractionHttpTest.Web.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.config.name=slack-http-test", "server.address=127.0.0.1"})
class SlackInteractionHttpTest {
    private static final String PATH = "/slack/actions";
    private static final String TEST_KEY = "local-integration-test";

    @Configuration
    @EnableWebSecurity
    @ImportAutoConfiguration({ServletWebServerFactoryAutoConfiguration.class, WebMvcAutoConfiguration.class,
            HttpEncodingAutoConfiguration.class, DispatcherServletAutoConfiguration.class,
            JacksonAutoConfiguration.class, HttpMessageConvertersAutoConfiguration.class})
    @Import({SlackController.class, SlackActions.class, SlackReviewService.class, SlackRequestVerifierImpl.class, SlackServiceImpl.class, HttpConfig.class})
    static class Web {
        @Bean
        Clock clock() {
            return Clock.systemUTC();
        }

        @Bean
        SlackProperties properties() {
            var props = new SlackProperties();
            props.getSecurity().setSigningSecret(TEST_KEY);
            props.setBotToken("local-test-only");
            props.getWebhook().setOpinionUrl("https://example.org/test");
            props.setTeamId("T1");
            props.setAppId("A1");
            props.setVerificationChannel("C1");
            props.setBlogChannel("C2");
            props.setReviewers(Set.of("U1"));
            return props;
        }

        @Bean
        SecurityFilterChain chain(HttpSecurity http) throws Exception {
            return http.csrf(c -> c.disable()).authorizeHttpRequests(a -> a.requestMatchers(PATH).permitAll()
                    .anyRequest().denyAll()).build();
        }
    }

    @LocalServerPort int port;
    @MockitoBean UniversitiesRepository universities;
    @MockitoBean UsersRepository repository;
    @MockitoBean MethodsClient slack;

    private Users pending() {
        var user = Users.builder().build();
        user.startCertificateReview(LocalDateTime.parse("2026-01-01T09:00:00.123456"));
        user.updateUniversity(mock(Universities.class));
        when(repository.lockActiveUser(7L)).thenReturn(Optional.of(user));
        return user;
    }

    @ParameterizedTest
    @CsvSource({"+,approve,NEW_STUDENT_VERIFIED", "%20,approve,NEW_STUDENT_VERIFIED", "%20,reject,REJECTED"})
    void appliesSignedActionOnce(String space, String action, String status) throws Exception {
        Users user = pending();
        String form = form(action).replace("+", space);
        assertEquals(200, post(form, form));
        assertEquals(status, user.getVerificationStatus().name());
        String opposite = form("approve".equals(action) ? "reject" : "approve");
        assertEquals(200, post(opposite, opposite));
        assertEquals(status, user.getVerificationStatus().name());
    }

    @Test
    void blogOnlyAcknowledgesTheRightChannel() throws Exception {
        String blog = form("approve").replace("approve_student_verification", "blog_open_primary");
        assertEquals(403, post(blog, blog));
        blog = blog.replace("C1", "C2");
        assertEquals(200, post(blog, blog));
        verifyNoInteractions(repository, universities, slack);
    }

    @ParameterizedTest
    @ValueSource(strings = {"A1", "T1", "C1", "U1", "approve_student_verification", "block_actions"})
    void deniesUnexpectedOriginReviewerOrAction(String original) throws Exception {
        String invalid = form("approve").replace(original, "unexpected");
        assertEquals(403, post(invalid, invalid));
        verifyNoInteractions(repository, universities, slack);
    }

    @Test
    void staleButtonDoesNotChangeResubmission() throws Exception {
        var user = pending();
        String old = form("reject").replace("123456", "123455");
        assertEquals(200, post(old, old));
        assertEquals(VerificationStatus.PENDING, user.getVerificationStatus());
    }

    @Test
    void noSchoolCannotBeApprovedWithoutInput() throws Exception {
        var user = pending();
        user.updateUniversity(null);
        String plain = form("approve");
        assertEquals(200, post(plain, plain));
        assertEquals(VerificationStatus.PENDING, user.getVerificationStatus());
        String input = plain.replace("approve_student_verification", "approve_student_verification_with_input");
        assertEquals(200, post(input, input));
        assertEquals(VerificationStatus.PENDING, user.getVerificationStatus());
        Universities school = mock(Universities.class);
        when(universities.findByUniversityName("campus")).thenReturn(Optional.of(school));
        assertEquals(200, post(input, input));
        assertEquals(VerificationStatus.NEW_STUDENT_VERIFIED, user.getVerificationStatus());
        assertEquals(school, user.getUniversity());
    }

    @Test
    void malformedSignedBodyReturnsBadRequest() throws Exception {
        assertEquals(400, post("payload=%7B", "payload=%7B"));
        assertEquals(400, post("payload=%zz", "payload=%zz"));
        verifyNoInteractions(repository, universities, slack);
    }

    @Test
    void rejectsReencodedBodyEvenIfItDecodesToTheSameJson() throws Exception {
        String original = form("approve");
        assertEquals(401, post(original.replace("+", "%20"), original));
        verifyNoInteractions(repository, slack);
    }

    @Test
    void rejectsOversizedForm() throws Exception {
        assertEquals(413, post("x".repeat(2 * 1024 * 1024 + 1), ""));
        verifyNoInteractions(repository, slack);
    }

    private String form(String action) {
        String payload = """
                {"type":"block_actions","team":{"id":"T1"},"api_app_id":"A1",
                 "actions":[{"action_id":"%s_student_verification","value":"7:2026-01-01T09:00:00.123456"}],
                 "state":{"values":{"input_university_block":{"university_name":{"value":"campus"}}}},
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
