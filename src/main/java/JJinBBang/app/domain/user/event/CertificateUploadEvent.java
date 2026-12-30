package JJinBBang.app.domain.user.event;

import java.time.LocalDateTime;

public record CertificateUploadEvent(
        Long userId,
        LocalDateTime uploadedAt,
        String fileLink, // Google Drive URL
        String fileName
) {
}
