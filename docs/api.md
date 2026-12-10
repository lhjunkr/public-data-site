# API

운영 주소는 `https://chajaga.com`입니다. 화면이 쓰는 공개 API와 로그인 · 관리용(ADMIN) API를 모두 적었습니다. [README로 돌아가기](../README.md)

| 메서드 | 경로 | 설명 |
|---|---|---|
| `GET` | `/health` | 상태 확인 · 실행 중인 버전(커밋 7자리) |
| `GET` | `/api/v1/regions/sido` | 시도 코드 · 이름 목록 |
| `GET` | `/api/v1/job-statuses` | 취업 상태 코드 · 이름 목록 |
| `GET` | `/api/v1/categories` | 분야 탭 · 세부 칩 목록 |
| `GET` | `/api/v1/data-status` | 정책 정보 기준 시각 (마지막으로 성공한 수집의 시작 시각) |
| `POST` | `/api/v1/policies/match` | 조건에 맞는 정책 매칭 (목록, 긴 글 제외). 같은 결과가 나오는 조건의 두 번째 검색부터는 DB 없이 응답(결과 캐시, 정규화가 끝나면 비움) |
| `GET` | `/api/v1/policies/{id}` | 정책 하나의 지원 내용. 같은 IP에서 1분에 30번까지(넘으면 `429`) |
| `POST` | `/api/v1/feedback` | 의견 보내기 (`message` 필수, `email` · `consent` 선택) |
| `GET` | `/api/v1/subscriptions/available` | 알림 구독을 받을 수 있는가 `{available}` — 서버에 메일 발송 키가 없으면 `false`(화면은 '알림 받기'를 숨김) (D-032) |
| `POST` | `/api/v1/subscriptions` | 알림 구독 신청 `{email, age, sido, income?, job?, consent}` → `202`. 확인 메일만 보내고 아직 구독은 아님. 같은 IP 10분 3번 · 같은 주소 10분 1통 |
| `POST` | `/api/v1/subscriptions/confirm` | 확인 메일 링크의 토큰으로 구독 시작 `{token}` → `200` · 없음/이미 씀 `404` · 24시간 지남 `410` |
| `POST` | `/api/v1/subscriptions/unsubscribe?t=토큰` | 수신거부(1클릭) — 그 주소의 구독 · 신청을 모두 삭제 `200`(이미 해지돼도 `200`). 메일 앱의 '구독 취소' 버튼(RFC 8058 `List-Unsubscribe-Post`)과 수신거부 페이지가 부름 |
| `POST` | `/api/v1/usage/tab?code=housing` | 탭 · 칩을 누른 횟수에 1 더하기 (화면이 보냄, `204`). 화면에 있는 코드만 받음 |
| `GET` | `/api/v1/me` | 로그인 상태 `{loginAvailable, loggedIn}`. 로그인했을 때만 CSRF 토큰(`csrfHeader` · `csrfToken`)을 함께 줌. 비로그인에게는 세션 · 쿠키를 만들지 않음 (D-031) |
| `GET` | `/oauth2/authorization/kakao` | 카카오 로그인 시작(카카오로 `302`). 같은 IP에서 1분에 10번까지. 로그인이 끝나면 `/`로 돌아옴 |
| `POST` | `/logout` | 로그아웃(`204`). `X-CSRF-TOKEN` 헤더 필수 — 값은 `GET /api/v1/me`에서 받음 |
| `GET` | `/api/v1/me/favorites` | (로그인) 서버에 저장된 즐겨찾기 — 지금의 제목 · 분류 · 마감일 `{items, max}` |
| `PUT` · `DELETE` | `/api/v1/me/favorites/{policyId}` | (로그인 · CSRF) 저장 · 해제 `204`. 없는 정책 `404`, 200개 넘으면 `409` |
| `POST` | `/api/v1/me/favorites/merge` | (로그인 · CSRF) 로그인 직후 한 번: 브라우저 목록을 합치고 전체 목록을 돌려줌 `{items, max, added}` |
| `DELETE` | `/api/v1/me` | (로그인 · CSRF) 회원 탈퇴 `204` — 회원 · 즐겨찾기 삭제 → 카카오 연결 끊기 → 세션 삭제 |
| `GET` | `/p/{id}` | 정책 상세 페이지(HTML, 서버 렌더링 · OG 태그 · 출처별 `noindex`). 같은 IP 1분 30번(상세 API와 같은 카운터) (D-030) |
| `GET` | `/p/{id}/deadline.ics` | 마감일 캘린더 파일(`text/calendar`, 알림 2개). 상시 · 마감 지남 · 없는 정책은 `404` (D-035) |
| `GET` | `/go/{id}` | 신청처로 이동(`302`, DB에 저장된 그 정책의 주소) + 하루 합계에 1. `?to=ref`는 참고 링크 |
| `GET` | `/sitemap.xml` | 검색엔진 제출용 주소 목록 — 홈 + 색인을 허용한 상세 페이지 `/p/{id}`만(D-030 규칙 그대로 · 비활성/숨김 제외). `lastmod` = 원본이 바뀐 날, 1시간 캐시 (D-037) |
| `GET` | `/robots.txt` | 크롤러 규칙(정적 파일) — `/go/` · `/oauth2/` · `/login/`만 막고 sitemap 위치를 알림. 상세 페이지는 막지 않고 `noindex`로 거름 (D-037) |
| `POST` | `/api/v1/admin/refresh` | 수집 → 성공하면 정규화. 기본(`youth`)은 매일 자동 갱신과 같은 일, `?source=kstartup` · `?source=myhome` · `?source=alio` · `?source=cleaneye`로 출처를 고름 (ADMIN) |
| `POST` | `/api/v1/admin/collect` · `/normalize` | 수집 · 정규화를 따로 실행 (ADMIN). 둘 다 `?source=kstartup` · `?source=myhome` · `?source=alio` · `?source=cleaneye`로 출처를 고름(기본 `youth`). 정규화가 한 번에 끄는 정책이 상한을 넘으면 반영하지 않고 `409`, 원본을 확인한 뒤 `/normalize?force=true`로 반영 (D-019) |
| `GET` | `/api/v1/admin/sources` | 소스별 수집 현황 — 출처마다 보이는 정책 수 · 숨긴 수 · 마지막 성공 · 가장 최근 실행(실패 사유 포함), 실행 중인 작업, 최근 실행 20건 (ADMIN, D-036) |
| `GET` | `/api/v1/admin/policies?q=` · `/policies/hidden` | 정책 찾기(번호 · 원본 번호 · 제목 일부, 30건) · 숨긴 정책 목록 (ADMIN, D-036) |
| `POST` | `/api/v1/admin/policies/{id}/hide` · `/unhide` | 정책 숨기기 `{reason}`(필수 1~200자) · 숨김 풀기. 숨기면 검색 · 상세 · 이동 · 즐겨찾기 · 주간 메일에서 빠지고 결과 캐시를 비움. 매일 갱신이 지나가도 유지 (ADMIN, D-036) |
| `GET` | `/api/v1/admin/feedback?status=NEW` | 받은 의견 목록, 최근 100건 (ADMIN) |
| `POST` | `/api/v1/admin/feedback/{id}/done` | 답장 · 처리 완료 표시, 이메일 삭제 (ADMIN) |
| `POST` | `/api/v1/admin/alert-test` | 디스코드로 시험 알림 한 건 (ADMIN) |
| `GET` | `/api/v1/admin/match-cache` | 매칭 결과 캐시 상태 — 세대(비운 횟수) · 결과 수 · 정책 수 · 적중 · 빗나감 (ADMIN) |
| `GET` | `/api/v1/admin/subscriptions` | 알림 구독 상태별 줄 수 `{active, pending}` — 주소는 보여 주지 않음 (ADMIN) |
| `POST` | `/api/v1/admin/subscriptions/digest` | 주간 요약을 지금 한 번 실행(예약과 같은 규칙: 마지막 처리 뒤 7일 지난 구독만). `?force=true`는 7일 조건 없이 — 시험용, 실제로 발송됨 (ADMIN) |
| `GET` | `/api/v1/admin/usage?days=7` | 사용 지표 날짜별 합계 — 검색(시도별) · 0건 검색 · 탭 · 신청처 이동(정책별) · 뺀 요청 (ADMIN) |

**ADMIN** = 스프링 시큐리티의 `ADMIN` 역할(D-036). 두 가지로 얻습니다. ① 관리자 화면: 카카오 로그인 + 회원번호가 `ADMIN_KAKAO_MEMBER_NOS`에 있음(`POST`는 `X-CSRF-TOKEN` 헤더 필요, 화면이 알아서 실음) ② 스크립트 · curl: `X-Admin-Token: <ADMIN_TOKEN 값>` 헤더 — 그 요청만 ADMIN이고 세션 · 쿠키를 만들지 않습니다. 비로그인 `401`, 일반 회원 `403`, 틀린 토큰 `401`.

매칭 요청 예시:

```bash
curl -X POST https://chajaga.com/api/v1/policies/match \
  -H "Content-Type: application/json" \
  -d '{"age": 25, "sido": "11", "job": "0013003", "income": 3000}'
```

| 필드 | 필수 | 설명 |
|---|---|---|
| `age` | 필수 | 나이 (19~120, 만 19세 이상 — D-041). 19 미만이면 `400` "찾아가는 만 19세 이상 청년 대상 서비스입니다." |
| `sido` | 필수 | 시도 코드 2자리. 예: `"11"` 서울 |
| `job` | 선택 | 취업 상태 코드. 예: `"0013003"` 미취업자. 비우면 취업 상태로 거르지 않습니다 |
| `income` | 선택 | 연소득(만원). 비우면 금액 기준이 있는 정책은 `UNKNOWN`으로 나옵니다 |

응답 형태:

```json
{
  "count": 1,
  "policies": [
    {
      "id": 1,
      "title": "…",
      "categoryLarge": "…",
      "categoryMedium": "…",
      "applyPeriodText": "…",
      "applyUrl": "…",
      "refUrl": "…",
      "incomeStatus": "MET",
      "incomeNote": null,
      "needsCheck": true,
      "categories": ["housing.rent"],
      "source": "youth",
      "applyStartDate": "2026-11-25",
      "applyEndDate": "2026-12-20",
      "ageFree": false,
      "periodNeedsCheck": false
    }
  ]
}
```

`incomeStatus`는 `MET`(충족) / `NOT_MET`(미충족) / `UNKNOWN`(판단불가) 중 하나입니다. `categories`는 세부 칩 코드(`탭.칩`)이고, 이름은 `GET /api/v1/categories`에서 얻습니다. `source`는 출처(`youth` 온통청년 · `kstartup` K-Startup 창업지원 공고 · `myhome` 마이홈 공공주택 모집공고 · `alio` 잡알리오 공공기관 채용 · `cleaneye` 클린아이 지방공공기관 채용)이고, 온통청년이 아닌 공고는 원본에 소득 조건이 없어 `incomeStatus`가 늘 `UNKNOWN`입니다(화면은 소득 뱃지를 숨김). `applyStartDate` · `applyEndDate`는 접수 시작일 · 마감일(`YYYY-MM-DD`, 마감일이 `null`이면 상시)이고, `ageFree`는 나이 조건이 없는 정책입니다(원본에 나이 칸이 있는 온통청년 · K-Startup만 `true`가 될 수 있음). `periodNeedsCheck`는 마감일이 없는데 온통청년 원본의 신청기간 구분이 '마감'인 정책으로, 결과에서 빼지 않고 화면이 '상시' 대신 '신청기간 확인'으로 표시합니다. 결과는 인기순(원본 조회수 → 마감이 가까운 순)으로 오고, 화면이 마감 임박순으로 다시 줄 세울 수 있습니다(D-033). 입력이 잘못되면(나이 누락, 없는 시도 · 취업 상태 코드 등) `400`과 사유를 돌려줍니다.

지원 내용 같은 긴 글은 목록에 싣지 않습니다(응답의 54%였음, D-027). 화면에서 펼칠 때 `GET /api/v1/policies/{id}`로 하나씩 받습니다.

```json
{ "id": 240, "title": "…", "supportContent": "…" }
```

없거나 비활성인 정책은 `404`, id가 숫자가 아니면 `400`입니다. 상세 조회는 정책을 하나씩 내주는 입구라, id를 차례로 불러 전체를 통째로 가져가지 못하게 IP마다 요청 수를 제한합니다(D-023).
