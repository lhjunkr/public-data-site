# 로컬 실행 · 배포

[README로 돌아가기](../README.md) · 출시 전 점검은 [release-checklist.md](release-checklist.md)

## 로컬 실행

준비물: JDK 21, Docker, 온통청년 Open API 인증키 (나머지 4개 출처를 받으려면 공공데이터포털 인증키)

```bash
git clone https://github.com/lhjunkr/public-data-site.git
cd public-data-site
cp .env.example .env
docker compose up -d
./gradlew bootRun
```

`.env`에 채울 값:

| 이름 | 설명 |
|---|---|
| `MYSQL_ROOT_PASSWORD` · `MYSQL_DATABASE` · `MYSQL_USER` · `MYSQL_PASSWORD` | 로컬 MySQL 컨테이너 설정 |
| `YOUTH_API_KEY` | 온통청년 Open API 인증키 |
| `DATA_GO_KR_KEY` | 공공데이터포털 일반 인증키(Decoding). K-Startup · 마이홈 · 잡알리오 · 지방공공기관이 함께 쓴다. 비우면 그 출처 수집만 실패한다 |
| `ADMIN_TOKEN` | 관리용 엔드포인트를 스크립트 · curl로 부를 때 `X-Admin-Token` 헤더에 넣는 임의의 문자열 |
| `ADMIN_KAKAO_MEMBER_NOS` | 관리자 화면(`/admin.html`)에 들어갈 카카오 회원번호 (선택, 쉼표로 구분). 카카오 로그인 키가 있어야 쓸 수 있다. 회원번호는 로그인한 뒤 `member` 표의 `provider_user_id` |
| `KAKAO_ADMIN_KEY` | 탈퇴 때 카카오 연결 끊기용 어드민 키 (선택). 콘솔에서 연결 끊기만 허용한다. 비우면 연결 끊기만 건너뜀 |
| `RESEND_API_KEY` | 알림 구독 메일 발송 (선택). Resend에서 'Sending access' · 도메인 `mail.chajaga.com`으로 좁힌 키. 비우면 구독 기능만 꺼진다 |
| `APP_BASE_URL` | 확인 메일 속 링크의 앞부분 (선택, 기본 `https://chajaga.com`). 로컬에서 링크를 눌러 보려면 `http://localhost:8080` |
| `ALERT_WEBHOOK_URL` | 디스코드 웹훅 (선택, 로컬에서는 보통 비움). 비우면 알림이 꺼진다 |
| `KAKAO_CLIENT_ID` · `KAKAO_CLIENT_SECRET` | 카카오 로그인 (선택). Kakao Developers의 REST API 키와 그 키의 '카카오 로그인' 클라이언트 시크릿. 키의 리다이렉트 URI에 `http://localhost:8080/login/oauth2/code/kakao`를 등록한다. 둘 다 비우면 로그인만 꺼진다 |

앱이 뜨면 Flyway가 표를 만듭니다. 처음에는 데이터가 비어 있으므로 갱신을 한 번 실행합니다. 이후에는 매일 새벽 출처마다 정해진 시각(`batch.crons.*`)에 자동으로 돕니다.

```bash
curl -X POST http://localhost:8080/api/v1/admin/refresh -H "X-Admin-Token: <ADMIN_TOKEN 값>"
```

기본은 온통청년이고, 나머지 출처는 `?source=kstartup` · `myhome` · `alio` · `cleaneye`를 붙여 한 번씩 실행합니다.

테스트 (실제 MySQL을 쓰므로 `docker compose up -d` 상태에서):

```bash
./gradlew test
```

## 배포

`main`에 머지되면 자동으로 배포됩니다 (D-013).

1. GitHub Actions가 build + test를 돌립니다.
2. 통과하면 이미지를 만들어 `lhjunkr/policy-match:<커밋 7자리>`로 Docker Hub에 올립니다.
3. SSH로 앱 서버의 [`deploy.sh`](../deploy/app/deploy.sh)를 실행합니다. 새 이미지를 내려받아 다시 띄우고 `/health`를 확인합니다.
4. 공개 URL의 `/health` 버전이 방금 커밋인지 확인합니다.

문제가 생기면 앱 서버에서 이전 커밋으로 되돌립니다.

```bash
./deploy.sh <이전 커밋 7자리>
```

앱이 한 대라 배포 · 재시작마다 40 ~ 50초 동안 Caddy가 점검 화면(`503` + `Retry-After`)을 냅니다. 세션이 앱 메모리에 있어 로그인한 사람은 로그아웃됩니다 (D-031).

Caddy 설정([`deploy/app/Caddyfile`](../deploy/app/Caddyfile))은 자동 배포 대상이 아닙니다. 바꾸면 앱 서버의 `~/policy/Caddyfile`에 복사한 뒤 다시 읽힙니다(연결을 끊지 않음).

```bash
docker compose exec caddy caddy reload --config /etc/caddy/Caddyfile --adapter caddyfile
```

서버용 설정은 [`deploy/app`](../deploy/app)과 [`deploy/db`](../deploy/db)에 있습니다. `.env.example`에는 변수 이름만 있고, 실제 값은 서버의 `.env`와 GitHub Secrets에만 둡니다.

서버의 `docker-compose.yml` · `.env`는 자동 배포가 옮기지 않습니다. 설정을 바꿀 때는 리포 파일과 `diff`로 맞춘 뒤 복사하고 `docker compose up -d app`으로 다시 읽힙니다. 운영에서 로그인 · 알림 구독을 켠 절차는 [`scripts/enable-login-subscribe.sh`](../scripts/enable-login-subscribe.sh)에 있습니다(키는 화면 · 명령 기록에 남기지 않고 SSH로 전달, 다시 실행해도 결과가 같음).

출시나 큰 배포 전에는 [`docs/release-checklist.md`](release-checklist.md)대로 점검합니다. 자동 항목은 `bash scripts/release-check.sh`(바깥) · `bash scripts/release-check-server.sh`(서버)가 PASS/FAIL로 판정하고, 나머지는 화면 · 휴대폰 · 실제 계정으로 확인합니다.
