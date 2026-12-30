# Slack 공용 봇 전환

## 요청 경로와 권한

공용 앱의 Interactivity Request URL은 `https://api.jjinbbang.kr/slack/actions`이다. 서버는 원문 서명과 시각, 워크스페이스, 앱, 채널, 액션을 확인한다. 블로그의 `blog_open_primary`는 링크 버튼이라 빈 200으로 응답한다. 회원 심사에서는 추가로 Slack 멤버 ID 허용 목록을 확인한다. 앱 공동 작업자 권한과 회원 심사 권한은 각각 관리한다.

인증 요청은 봇의 `chat:write`로 게시한다. 승인과 반려는 활성 회원의 최신 대기 건에만 허용한다. 버튼에는 회원 ID와 마이크로초 단위 신청 시각을 포함한다. 외부 OCR과 Slack 전송은 DB 잠금 밖에서 실행한다. DB 커밋 후 원본 메시지를 심사 결과로 바꾼다. 잘못된 학교명이나 이미 처리한 요청에 대한 안내는 클릭한 담당자만 볼 수 있다. 메시지 수정에 실패하면 DB에서 결과를 확인한 뒤 메시지만 복구한다.

## 배포 순서

1. 공용 앱의 워크스페이스, 앱 ID, 봇 ID, `chat:write` 범위 및 인증 채널 참여를 확인한다. 기존 앱의 다른 채널, 사용자 의견 전용 비공개 웹훅과 기존 블로그 Request URL을 확인한다. 비공개 문의를 다른 채널로 전송하지 않는다.
2. 운영 중인 API 이미지 digest와 Argo CD revision을 기록한다. 이전 런타임 설정은 접근이 제한된 Secret에 복구할 수 있도록 보관한다. 토큰과 서명 키, 웹훅, 증명서 URL은 로그나 저장소에 기록하지 않는다.
3. 해당 환경의 `security-path.yml`에서 `security.path.permit-all.POST`의 기존 `/api/admin/slack/verification`만 `/slack/actions`로 바꾼다. 인증을 생략하는 범위를 다른 메서드나 경로까지 넓히지 않는다.
4. 런타임 설정에 아래 항목을 반영한다. 같은 앱의 봇 토큰과 서명 키를 사용하고, 승인자는 Slack 멤버 ID 목록으로 지정한다. 더 이상 사용하지 않는 `slack.webhook.verify-url`은 제거한다.

```yaml
slack:
  team-id: <workspace-id>
  app-id: <shared-app-id>
  bot-token: <secret>
  security:
    signing-secret: <secret>
  verification-channel: <verification-channel-id>
  blog-channel: <blog-notification-channel-id>
  reviewers:
    - <authorized-member-id>
  webhook:
    opinion-url: <existing-private-channel-webhook>
```

5. ARM64 이미지 검증 후 GitOps에서 해당 환경 이미지 digest만 변경한다. 운영은 legacy overlay와 API Deployment가 대상이다. 이전 Pod가 교체되기 전에는 콜백 주소를 변경하지 않는다. 실제 Pod imageID, readiness, Redis와 DB 상태, Argo CD 동기화를 확인한다.
6. 서명 없는 빈 POST가 401인지 확인하고 공용 앱의 Request URL을 바꾼다. 블로그 URL 버튼이 정상 동작하고 Slack 오류 표시가 없는지 확인한다. 승인된 테스트 범위에서만 인증 전송과 심사, 메시지 갱신을 확인한다.
7. 기존 대기 건은 최신 제출 내역과 맞는 한 건만 재발행한다. 신청 시각이 없는 기존 회원에 한해 버튼 값에 `회원ID:undated`를 사용한다. 신규 제출이 있으면 이 버튼은 무효가 된다. 동일 요청의 전송 여부가 불명확하면 채널 기록을 확인한 뒤 처리한다.
8. 사용자 의견은 기존 전용 웹훅을 계속 사용한다. 비공개 채널 담당자가 공용 앱을 초대하고 동일 채널이 확인된 뒤 의견 발송을 공용 봇으로 이관한다. 모든 기존 연동이 전환되고 복구 필요가 없을 때 기존 앱을 제거한다.

## 복구

Slack Request URL을 이전 블로그 주소로 되돌린다. 이전 API 런타임 설정과 보안 경로를 먼저 복원하고, 배포 전 이미지 digest로 GitOps를 복구해 해당 Deployment만 동기화한다. 새 Pod의 imageID와 health를 확인한다. 이미 완료한 회원 심사 결과는 되돌리거나 재실행하지 않는다.
