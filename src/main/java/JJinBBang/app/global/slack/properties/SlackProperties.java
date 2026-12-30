package JJinBBang.app.global.slack.properties;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.validation.annotation.Validated;

import java.util.Set;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Getter
@Setter
@Component
@Validated
@ConfigurationProperties(prefix = "slack")
public class SlackProperties {

    @NotBlank
    private String botToken;
    @NotBlank
    private String teamId;
    @NotBlank
    private String appId;
    @NotBlank
    private String verificationChannel;
    @NotBlank
    private String blogChannel;
    @NotEmpty
    private Set<@NotBlank String> reviewers = Set.of();
    @Valid
    private Webhook webhook = new Webhook();
    @Valid
    private Security security = new Security();

    @Getter
    @Setter
    public static class Webhook {
        @NotBlank
        private String opinionUrl;
    }

    @Getter
    @Setter
    public static class Security {
        @NotBlank
        private String signingSecret;
    }
}
