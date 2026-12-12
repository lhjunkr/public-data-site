# scripts — 측정 · 점검 · 운영 스크립트

앱 코드에는 들어가지 않는 도구입니다. 수치를 잰 방법을 남겨 두려는 목적이라, 문서(`docs/`)의 숫자는 대부분 여기 있는 스크립트 중 하나로 다시 잴 수 있습니다. 사용법은 각 파일 맨 위 주석에 있습니다.

- 별도 표시가 없으면 **읽기만** 합니다(DB · 서버 설정을 바꾸지 않음).
- 비밀값(API 키 · 관리 토큰)은 실행 중에 입력받거나 `.env`에서 읽고, 화면 · 명령 기록에 남기지 않습니다.
- `samples/`(응답 원본)와 `build/`(실행 결과)는 리포에 올라가지 않습니다(`.gitignore`).

## 출시 · 운영

| 파일 | 하는 일 | 실행 위치 |
|---|---|---|
| [`release-check.sh`](release-check.sh) | 출시 전 점검 — 바깥(인터넷)에서 운영 사이트를 PASS/FAIL로 판정 ([점검표](../docs/release-checklist.md) '자동 · 바깥') | 맥 |
| [`release-check-server.sh`](release-check-server.sh) | 출시 전 점검 — 서버 안쪽(설정된 키 · 새벽 갱신 · 예약 작업 · 백업) ([점검표](../docs/release-checklist.md) '자동 · 서버') | 맥 → SSH |
| [`enable-login-subscribe.sh`](enable-login-subscribe.sh) | 운영에서 카카오 로그인 · 관리자 화면 · 알림 구독을 켬. **서버 `.env`를 바꿈**(백업 후, 다시 실행해도 결과 같음) | 맥 → SSH |
| [`check-logs-server.sh`](check-logs-server.sh) | 운영 로그 보존 · 컨테이너 출력 자르기 확인 | 맥 → SSH |
| [`check-sort-server.sh`](check-sort-server.sh) | 정렬 · 배지 운영 확인 (D-033) | 맥 → SSH |
| [`check-usage-server.sh`](check-usage-server.sh) | 운영 사용 지표 확인. 조회할 때 메모리의 값을 먼저 DB에 씀 | 맥 → SSH |
| [`table-counts.sql`](table-counts.sql) | 테이블별 정확한 행 수 (D-026 복구 연습 · 운영 점검) | DB |

## 로컬 확인 (기능별 한 번에)

테스트 → 앱 실행 → 실제 API 호출 → DB 집계 → 앱 종료를 한 번에 돌립니다. 결과 원문은 `build/`에 남습니다.

| 파일 | 확인하는 것 |
|---|---|
| [`check-myhome-local.sh`](check-myhome-local.sh) | 마이홈 정규화 · 검색 · 상세 |
| [`check-alio-local.sh`](check-alio-local.sh) | 잡알리오 갱신 2회(멱등) · 이탈 예측 |
| [`check-cleaneye-local.sh`](check-cleaneye-local.sh) | 지방공공기관 갱신 2회 · 잡알리오 중복 측정 |
| [`check-recruit-local.sh`](check-recruit-local.sh) | 공공기관 채용 탭 · 분류 API |
| [`check-schedule-local.sh`](check-schedule-local.sh) | 출처별 매일 갱신(예약 시각을 몇 분 뒤로 당겨 실행) |
| [`check-cache-local.sh`](check-cache-local.sh) | 결과 캐시 끈 앱 / 켠 앱 비교 |
| [`check-logs-local.sh`](check-logs-local.sh) | 로그 파일이 재시작 뒤에도 남는지 · 알림 시험 |
| [`check-usage-local.sh`](check-usage-local.sh) | 사용 지표(검색 · 탭 · 신청하기) |
| [`check-sort-local.sh`](check-sort-local.sh) | 정렬 · 마감 배지 · 나이 무관 배지 (D-033) |

## 성능 측정 ([performance](../docs/performance.md), D-027)

| 파일 | 하는 일 |
|---|---|
| [`measure.sh`](measure.sh) | 같은 요청을 N번 보내 구간별(DNS · TCP · TLS · 서버 처리 · 내려받기 · 전체) p50 · p95 |
| [`measure-cache.sh`](measure-cache.sh) | 결과 캐시 Before / After (운영) |
| [`load-match.js`](load-match.js) | k6 동시 사용자 부하 |
| [`match-25-seoul.json`](match-25-seoul.json) | 측정에 쓰는 요청 본문(25세 · 서울) |
| [`response-size.py`](response-size.py) | 매칭 응답 크기를 필드별로 나눔 |
| [`gzip-size.py`](gzip-size.py) | 압축 후 크기 · 전송 왕복 수 예측 |
| [`explain-match.sql`](explain-match.sql) | 매칭 SQL 실행 계획 · 실제 시간 |
| [`explain-region.sql`](explain-region.sql) · [`explain-region.sh`](explain-region.sh) | 지역 확인 방식별 SQL 시간 · 결과 건수 비교 |

## 데이터 분석 · 품질 ([quality-check](../docs/quality-check.md))

| 파일 | 하는 일 |
|---|---|
| [`quality-check.sql`](quality-check.sql) | 정규화 직후 서비스 대상 정책의 상태 |
| [`age-income-samples.sql`](age-income-samples.sql) | 나이 표시값의 실제 의미 · 소득 금액 단위를 원문과 대조 |
| [`category-distribution.sql`](category-distribution.sql) | 분류 분포 (D-018 범위 확대 설계) |
| [`field-lengths.sql`](field-lengths.sql) | 원본 필드 길이 (참고 URL이 칸보다 길어 정규화가 멈춘 사고 대응) |
| [`kstartup-overlap.sql`](kstartup-overlap.sql) | 온통청년 ↔ K-Startup 겹침 |

## 신청 완주 가이드 ([guide-pipeline](../docs/guide-pipeline.md), D-039 · D-041)

| 파일 | 하는 일 |
|---|---|
| [`guide-measure-server.sh`](guide-measure-server.sh) | 아래 SQL 3개를 운영 DB에서 실행, 결과를 `build/`에 저장 (맥 → SSH) |
| [`guide-fill-rate.sql`](guide-fill-rate.sql) | 출처별 원문 칸 채움률 · 민감 후보(규칙 4)와 키워드별 건수 · 18세 미만 구독 수(규칙 1) · 신청 · 참고 링크 유무와 도메인 · 나이 하한 분포 |
| [`guide-gold-candidates.sql`](guide-gold-candidates.sql) | 정답 세트 후보(묶음 6개 · 약 50개) |
| [`guide-docs-export.sql`](guide-docs-export.sql) | 서류 칸 원문 내보내기 → 서류 사전 초안 |
| [`guide-docs-freq.py`](guide-docs-freq.py) | 서류 사전([`documents.tsv`](../docs/guide-dictionary/documents.tsv))을 서류 원문에 붙여 연결률 · 항목별 빈도 · 연결 안 된 이름 (12/11) |
| [`guide-gold-export.sh`](guide-gold-export.sh) · [`guide-gold-export.sql`](guide-gold-export.sql) | 정답 세트 20개 + 예시 1개의 원문을 운영 DB에서 스냅숏으로 내보냄 (맥 → SSH, 12/11) |
| [`guide-gold-build.py`](guide-gold-build.py) | 정답 세트 검사(근거 일치 · 숫자 일치 · 허용 값 · 1년 금액 · 문체) + 사람이 읽는 `docs/guide-gold/{id}.md` 생성 (12/11) |
| [`guide-ai-input.py`](guide-ai-input.py) | AI 입력 글의 기준 구현 → `src/test/resources/guide/ai-input-2026-12-11.jsonl`(Java `GuideInput`과 한 글자씩 비교, 12/12) |
| [`guide-pilot-export.sh`](guide-pilot-export.sh) · [`guide-pilot-export.sql`](guide-pilot-export.sql) · [`guide-pilot-population.sql`](guide-pilot-population.sql) | Gemini 파일럿 추가 10건 원문 스냅숏 + 출처별 모집단(정책 수 · 원문 글자) → `docs/guide-pilot/` (맥 → SSH, 12/12). 실행은 `./gradlew guidePilot` |

## 새 데이터원 표본 ([sources](../docs/sources/), D-029)

| 파일 | 하는 일 |
|---|---|
| [`fetch-samples.sh`](fetch-samples.sh) | 새 데이터원 응답 원본을 `samples/`에 받음 |
| [`analyze-samples.py`](analyze-samples.py) | 표본의 필드별 분포 (`docs/sources/*.md` 숫자의 출처) |
| [`lh-overlap.py`](lh-overlap.py) | LH 공고 ↔ 마이홈 겹침 (LH를 붙이지 않은 근거) |
| [`mask-url.sh`](mask-url.sh) | 클립보드의 API 주소에서 `serviceKey` 값만 가려 출력 |
