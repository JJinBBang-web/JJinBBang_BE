package JJinBBang.app.global.slack.service;

import JJinBBang.app.domain.user.event.CertificateUploadEvent;

public interface SlackService {
    void sendVerifyMessage(CertificateUploadEvent upload, boolean needsInput);
    void sendOpinionMessage(Long userId, String opinion);
}
