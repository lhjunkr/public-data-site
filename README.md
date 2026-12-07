# 찾아가 — 청년 정책 · 지원 공고 찾기

[![CI](https://github.com/lhjunkr/public-data-site/actions/workflows/ci.yml/badge.svg)](https://github.com/lhjunkr/public-data-site/actions/workflows/ci.yml)

나이 · 사는 지역 · 취업 상태 · 연소득을 넣으면, 공공 출처 5곳의 청년 정책 · 창업 지원 · 공공주택 · 공공기관 채용 공고 가운데 **나에게 해당될 수 있는 것만** 좁혀 보여 주는 서비스입니다.

**https://chajaga.com**

> 자격을 판정하지 않습니다. 후보를 좁혀 줄 뿐이며, 최종 자격은 각 정책의 신청처에서 확인해야 합니다.

| 2026-12-07 기준 | |
|---|---|
| 데이터 | 공공 출처 5곳 · 정책 · 공고 **5,470건** · 매일 새벽 자동 갱신 |
| 예: 25세 · 서울 | **767건**으로 좁힘 |
| 성능 | 응답 1.17초 → **0.35초** · 동시 처리량 **7.7배** |
| 품질 | 테스트 **489개**(실제 MySQL) · 설계 결정 38건 기록 |
| 운영 | 2026-09-15 공개 · 자동 배포 · 디스코드 알림 · 백업 3곳 · 출시 전 점검 전 항목 통과 |

## 문제와 해결

공공 데이터의 자격 조건은 바로 비교할 수 없는 모양입니다. 직접 수집해 잰 결과입니다.

- **지역** — 정책 하나에 시군구 코드가 콤마로 평균 55개
- **나이** — '제한 여부' 표시와 실제 값이 어긋남 (742건 중 172건)
- **소득** — 원 · 만원 단위가 섞이고, 35.7%는 기준이 글로만 적혀 있음
- **원본 API** — 정상 키로도 가끔 `400` · `403`

그래서 원본을 매일 수집해 비교할 수 있는 형태로 정규화하고, 나이 · 시도 · 취업 상태 · 소득으로 한 번에 좁힙니다. 원칙은 **판정하지 않고 좁힌다**입니다. 비교할 수 없는 조건은 빼지 않고 `판단불가` · '추가 자격 확인 필요'로 남깁니다. 받을 수 있는 정책을 잘못 빼는 것이 더 나쁘기 때문입니다.

→ 조건별 해결 방법: [설계 상세](docs/architecture.md#2-문제별-해결) · 측정 방법과 원문 대조: [quality-check](docs/quality-check.md)

## 주요 기능

- **조건 검색** — 나이 · 시도(필수), 취업 상태 · 연소득(선택). 소득은 `충족` / `미충족` / `판단불가`로 표시
- **좁혀 보기** — 분야 탭 · 세부 칩 · 결과 안 키워드 · 인기순 / 마감 임박순 · 마감 배지
- **주소로 공유** — 조건이 주소 `#` 뒤에 남아 새로고침 · 링크로 같은 결과 (서버로 보내지 않음)
- **정책 상세 페이지** `/p/{id}` — 카카오톡 미리보기 · 검색 노출(출처별)
- **즐겨찾기 · 마감일 캘린더**(.ics · Google 캘린더) — 로그인 없이 사용
- **카카오 로그인(선택)** — 회원번호만 받음 · 기기 사이 즐겨찾기 공유 · 탈퇴 즉시 삭제
- **주간 알림 메일** — 이중 확인 · 1클릭 수신거부
- **관리자 화면** — 수집 현황 · 수동 수집 · 의견 처리 · 정책 숨김

→ 기능별 동작: [설계 상세](docs/architecture.md#3-화면-기능) · API 전체: [api.md](docs/api.md)

## 아키텍처

```mermaid
flowchart LR
    user(["사용자"])
    apis["공공 API 5개<br/>온통청년 · 공공데이터포털 4개"]
    ext["카카오 로그인 · Resend 메일"]
    discord["디스코드 알림"]

    subgraph oci ["Oracle Cloud · VM 2대"]
        subgraph appvm ["앱 서버"]
            caddy["Caddy<br/>HTTPS"]
            app["Spring Boot<br/>화면 · API · 매일 갱신"]
        end
        subgraph dbvm ["DB 서버"]
            db[("MySQL 8.4")]
        end
    end

    gha["GitHub Actions<br/>테스트 → 이미지 → 배포"]
    b2[("외부 백업<br/>암호화 · 7일")]

    user -- "HTTPS" --> caddy --> app
    app -- "사설 IP" --> db
    app -- "수집" --> apis
    app --> ext
    app -- "실패 · 의견" --> discord
    db -- "매일 백업" --> b2
    gha -- "main 머지 시" --> app
```

- **앱 서버와 DB 서버를 분리** — 1GB 서버 한 대에 함께 올리면 한쪽 부하가 다른 쪽을 멈춤
- **외부 입구는 Caddy(80 · 443)뿐** — 앱 포트와 DB는 인터넷에 열지 않음
- **원본을 그대로 보관** — 규칙을 바꾸면 다시 수집하지 않고 정규화만 다시 돌림 (몇 번 돌려도 결과가 같음)

→ 구성 이유 · 데이터 흐름 · 전체 그림: [설계 상세](docs/architecture.md#4-아키텍처)

## 기술 스택

| 구분 | 기술 |
|---|---|
| 백엔드 | Java 21 · Spring Boot 4.1 · Spring Security 7(카카오 OAuth2) |
| 데이터 | MySQL 8.4 · Flyway(V1 ~ V16) · JdbcTemplate · Caffeine(결과 캐시) |
| 화면 | 정적 HTML + `fetch` · Thymeleaf(상세 페이지) |
| 외부 연동 | RestClient — 공공 API 5개 · Resend 메일 · 카카오 |
| 인프라 | Docker Compose · Caddy · Oracle Cloud VM 2대 · GitHub Actions(CI/CD) |
| 운영 | 디스코드 알림 · UptimeRobot · 매일 백업(두 서버 + 외부 저장소) |
| 테스트 | JUnit 5 · MockMvc · 실제 MySQL로 489개 |

## 측정으로 고친 것

**성능** — 범위 인덱스가 병목이라고 짐작했지만, 실행 계획을 재 보니 범위 조건은 SQL의 2%이고 **지역 확인이 93%**였습니다. 시도 단위 표 → 긴 글 분리 → 응답 압축 순으로 고쳤습니다. ([performance](docs/performance.md))

| 항목 | Before | After |
|---|---|---|
| 처음 방문 응답 (p50) | 1.17초 | **0.35초** |
| 동시 5명 처리량 | 초당 1.37건 | **초당 10.5건** (7.7배) |
| 응답 크기 | 356KB | **28KB** |
| 같은 조건 재검색 (서버 안 p50) | 127ms | **4.5ms** (결과 캐시) |

**장애** — 로그 저장 → 되돌리기 → 원인 측정 → 수정 → 결정 기록 순서로 처리했습니다. ([사건 전체](docs/project-summary.md#4-사건과-대응))

- **10/30 검색 결과 0건** — URL 542자가 칸(500자)을 넘어 정규화 전체가 되돌려짐 → 칸 2,048자 · 정책 단위로 실패 격리 (D-019)
- **10/30 정상 정책 30건 누락** — API 일시 오류로 끊긴 수집을 그대로 정규화 → '마지막으로 성공한 수집' 기준으로만 정규화 (D-017)
- **11/1 새벽 갱신 실패** — 일시적인 `403` → 화면은 전날 데이터로 계속 서비스 · 재시도 · 디스코드 알림 (D-022 · D-026)

## 핵심 설계 결정

| 결정 | 이유 | 기록 |
|---|---|---|
| 판정하지 않고 좁힌다 | 받을 수 있는 정책을 잘못 빼는 것이 더 나쁘다 | D-001 |
| 콤마 다중값을 연결 표로 | 콤마 문자열은 정확한 검색 · 집계 · 무결성 검사를 모두 잃는다 | [ADR-001](docs/adr/ADR-001.md) |
| 원본 보관 · 마지막 성공 수집 기준 정규화 | 다시 수집하지 않고 규칙만 바꿀 수 있고, 수집이 끊긴 날에도 정책이 빠지지 않는다 | D-008 · D-017 |
| 출처 5곳을 한 표에, 실패는 출처별로 | 화면 · 매칭은 한 표만 보고, 한 출처가 실패해도 다른 출처는 그대로다 | D-029 |
| 고치기 전에 재고, 예측을 먼저 적는다 | 짐작한 병목은 실제 원인의 2%였다 | D-027 |
| 필요한 정보만 받고, 쓰면 지운다 | 로그인은 회원번호만 · 비로그인 쿠키 0개 · 지운 데이터는 백업 포함 최대 7일 | D-031 · D-038 |

→ 결정 38건 전체와 근거: [decisions.md](docs/decisions.md) · 요약표: [설계 상세](docs/architecture.md#6-설계-결정-요약)

## 실행

준비물: JDK 21 · Docker · 온통청년 Open API 인증키

```bash
git clone https://github.com/lhjunkr/public-data-site.git
cd public-data-site
cp .env.example .env
docker compose up -d
./gradlew bootRun
```

`.env`에서 `change-me`로 된 값을 바꿉니다 — MySQL 비밀번호 2개 · `YOUTH_API_KEY`(온통청년 인증키) · `ADMIN_TOKEN`(아무 문자열) · `DATA_GO_KR_KEY`(나머지 4개 출처, 선택). 카카오 · 메일 키는 선택이며, 비우면 그 기능만 꺼집니다. 테스트는 `docker compose up -d` 상태에서 `./gradlew test`입니다.

→ 환경 변수 전체 · 첫 데이터 적재 · 배포 · 되돌리기: [deployment.md](docs/deployment.md)

## 한계와 다음 계획

- 학력 · 전공 등 특화 조건과 시군구 단위 매칭은 아직 하지 않음
- 앱이 한 대라 배포마다 40 ~ 50초 점검 화면이 나오고 로그인이 풀림 → 사용자가 생기면 무중단 배포
- 동시 처리량이 초당 약 10.5건에서 DB 서버 CPU에 막힘 (같은 조건은 캐시로 초당 30건)
- '인기순'이 원본 조회수 기준이라, 조회수가 없는 공고형 4개 출처는 사실상 마감 임박순

→ 전체 목록과 다음 단계: [설계 상세](docs/architecture.md#7-현재-한계와-다음-계획)

## 문서

| 문서 | 내용 |
|---|---|
| [project-summary](docs/project-summary.md) | 한 장 요약 — 기능 · 수치 · 타임라인 · 사건 · 결정 |
| [architecture](docs/architecture.md) | 설계 상세 — 문제 · 기능 · 구조 · 결정 · 한계 |
| [decisions](docs/decisions.md) | 설계 결정 기록 D-001 ~ D-038 |
| [api](docs/api.md) | API 전체 · 요청 · 응답 예시 |
| [deployment](docs/deployment.md) | 로컬 실행 · 환경 변수 · 배포 |
| [performance](docs/performance.md) | 성능 측정 · 원인 분석 · 개선 전후 |
| [quality-check](docs/quality-check.md) | 데이터 품질 측정 · 원문 대조 |
| [operations-log](docs/operations-log.md) | 운영 기록 · 출처별 데이터 규모 · 출시 전 점검 결과 |
| [release-checklist](docs/release-checklist.md) | 출시 전 점검표 |
| [erd](docs/erd.md) · [ADR-001](docs/adr/ADR-001.md) | 테이블 설계 · 연결 표 근거 |
| [sources](docs/sources/) | 새 데이터원 필드 분포 측정 |
| [retrospective](docs/retrospective.md) | 회고 |
| [scripts](scripts/README.md) | 측정 · 점검 · 운영 스크립트 목록 |

## 데이터 출처

- 온통청년 청년정책 Open API (국무조정실 · 한국고용정보원)
- K-Startup 사업공고 조회서비스 (창업진흥원 · 공공데이터포털)
- 마이홈 공공주택 모집공고 조회 서비스 (국토교통부 · 공공데이터포털)
- 잡알리오 공공기관 채용정보 조회서비스 (재정경제부 · 공공데이터포털)
- 클린아이 잡플러스 지방공공기관 채용정보 조회서비스 (행정안전부 · 공공데이터포털)
