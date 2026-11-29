#!/usr/bin/env bash
# 사용 지표 로컬 확인 (12/19): 테스트 → 앱을 띄워 브라우저처럼 검색 · 탭 · 신청하기를 누름 → 관리 API 로 보기
#   → 한 번 더 누르고 앱을 끔(종료 전 저장) → DB 의 오늘 칸을 직접 조회
#
# 사용: 리포 폴더에서  bash scripts/check-usage-local.sh   (약 3분)
#   먼저 Docker(MySQL)가 떠 있어야 하고, 8080 에 다른 앱이 없어야 한다.
#   curl 의 기본 User-Agent 는 "사람이 아님"으로 빠지므로, 브라우저 User-Agent 를 붙여 사람처럼 보낸다.
#   로컬 DB 의 오늘 usage_daily 칸은 처음에 지운다(확인을 깨끗하게). 운영 DB 와는 상관없다.
#   결과는 화면과 build/check-usage.txt 에 남는다.
set -uo pipefail
cd "$(dirname "$0")/.."

OUT=build/check-usage.txt
BASE=http://127.0.0.1:8080
UA="Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
APP=""
mkdir -p build
: > "$OUT"
log() { echo "$*" | tee -a "$OUT"; }
db() { docker compose exec -T mysql sh -c 'exec mysql --default-character-set=utf8mb4 -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" 2>/dev/null'; }
start_app() {
  java -jar "$JAR" > build/check-app.log 2>&1 &
  APP=$!
  for _ in $(seq 1 60); do
    curl -s -o /dev/null -m 2 "$BASE/health" && return 0
    sleep 1
  done
  log "앱이 60초 안에 뜨지 않았습니다 → build/check-app.log"; exit 1
}
stop_app() { if [ -n "$APP" ]; then kill "$APP" 2>/dev/null; wait "$APP" 2>/dev/null; APP=""; fi; }
trap 'stop_app' EXIT
admin() { grep '^ADMIN_TOKEN=' .env | sed 's/^ADMIN_TOKEN=/X-Admin-Token: /' | curl -sS -m 10 -H @- "$BASE$1"; }

if ! docker info > /dev/null 2>&1; then
  log "Docker 가 꺼져 있습니다. Docker Desktop 을 켜고(open -a Docker) docker compose up -d 부터 다시 하십시오."
  exit 1
fi
if ! docker compose exec -T mysql mysqladmin ping --silent > /dev/null 2>&1; then
  log "MySQL 컨테이너가 없습니다. docker compose up -d 부터 다시 하십시오."
  exit 1
fi
if curl -s -o /dev/null -m 2 "$BASE/health"; then
  log "8080 에서 앱이 이미 돌고 있습니다. 앱 창에서 Ctrl+C 로 끈 뒤 다시 실행하십시오."
  exit 1
fi

log "== 1. 테스트 ($(date '+%H:%M:%S'))"
./gradlew test > build/check-test.log 2>&1
rc=$?
cat build/test-results/test/*.xml | grep -o 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' \
  | awk -F'"' '{t+=$2; f+=$6; e+=$8} END {print "tests="t, "failures="f, "errors="e}' | tee -a "$OUT"
log "(gradle exit $rc)"
if [ "$rc" -ne 0 ]; then
  grep -E 'FAILED|Error|Exception' build/check-test.log | head -30 | tee -a "$OUT"
  exit 1
fi
./gradlew bootJar -q > build/check-bootjar.log 2>&1 || { log "bootJar 실패 → build/check-bootjar.log"; exit 1; }
JAR=$(ls build/libs/*.jar | grep -v -- '-plain' | head -1)

log "== 2. 앱 띄우기 (Flyway V11 → usage_daily 생성)"
start_app
echo "SELECT version, description, success FROM flyway_schema_history WHERE version = '11';" | db | tee -a "$OUT"
echo "DELETE FROM usage_daily WHERE stat_date = CURDATE();" | db

log "== 3. 브라우저처럼 누르기"
BODY='{"age":25,"sido":"11"}'
RES=$(curl -sS -m 20 -A "$UA" -H 'Content-Type: application/json' -d "$BODY" "$BASE/api/v1/policies/match")
ID=$(printf '%s' "$RES" | grep -o '"id":[0-9]*' | head -1 | cut -d: -f2)
log "검색 25세 · 서울: $(printf '%s' "$RES" | grep -o '"count":[0-9]*') · 첫 정책 id=$ID"
curl -sS -m 20 -o /dev/null -A "$UA" -H 'Content-Type: application/json' -d "$BODY" "$BASE/api/v1/policies/match"
log "검색 한 번 더 (캐시에서 답해도 센다)"
curl -sS -m 20 -o /dev/null -H 'Content-Type: application/json' -d "$BODY" "$BASE/api/v1/policies/match"
log "curl 기본 User-Agent 로 검색 1번 → excluded 로만 세져야 함"

CODES=$(curl -sS -m 10 "$BASE/api/v1/categories" | grep -o '"code":"[^"]*"' | cut -d'"' -f4)
TAB=$(echo "$CODES" | grep -v '\.' | head -1)
CHIP=$(echo "$CODES" | grep '\.' | head -1)
for code in all "$TAB" "$CHIP" nope; do
  log "탭 · 칩 $code → $(curl -s -o /dev/null -w '%{http_code}' -A "$UA" -X POST "$BASE/api/v1/usage/tab?code=$code") (nope 은 400 이어야 함)"
done

log "-- 활성 정책의 신청 주소 상태 (http(s) 가 아니면 화면에 신청하기 버튼이 없고 /go 도 404)"
sed "s/__TOP_ID__/${ID:-0}/" <<'SQL' | db | tee -a "$OUT"
SELECT CASE WHEN apply_url IS NULL OR TRIM(apply_url) = '' THEN '없음'
            WHEN apply_url REGEXP '^[[:space:]]*https?://' THEN 'http(s)'
            ELSE '그 밖' END AS apply_url,
       source, COUNT(*) AS policies
FROM policy WHERE active = TRUE GROUP BY 1, 2 ORDER BY 1, 2;
SELECT id, source, LEFT(apply_url, 70) AS other_apply_url
FROM policy
WHERE active = TRUE AND apply_url IS NOT NULL AND TRIM(apply_url) <> ''
  AND apply_url NOT REGEXP '^[[:space:]]*https?://'
LIMIT 5;
SELECT id, source, LEFT(COALESCE(apply_url, '(NULL)'), 70) AS apply_url, LEFT(COALESCE(ref_url, '(NULL)'), 70) AS ref_url
FROM policy WHERE id = __TOP_ID__;
SQL
GO_ID=$(echo "SELECT id FROM policy WHERE active = TRUE AND apply_url REGEXP '^[[:space:]]*https?://' ORDER BY view_count DESC, id LIMIT 1;" | db | tail -1)
log "신청하기 /go/$GO_ID (신청 주소가 http(s) 인 정책 중 조회수 1위) →"
curl -sS -m 10 -o /dev/null -A "$UA" -w '  %{http_code} · Location: %{redirect_url}\n' "$BASE/go/$GO_ID" | tee -a "$OUT"
log "참고 링크 /go/$GO_ID?to=ref → $(curl -s -o /dev/null -w '%{http_code}' -A "$UA" "$BASE/go/$GO_ID?to=ref") (참고 주소가 없으면 404)"
log "검색 1위 정책 /go/$ID → $(curl -s -o /dev/null -w '%{http_code}' -A "$UA" "$BASE/go/$ID") (신청 주소가 없으면 404 · 세지 않음)"
log "없는 정책 /go/987654321 → $(curl -s -o /dev/null -w '%{http_code}' -A "$UA" "$BASE/go/987654321") (404 여야 함)"

log "== 4. 관리 API (조회하면서 메모리 → DB)"
admin "/api/v1/admin/usage?days=1" | tee -a "$OUT"; echo | tee -a "$OUT"

log "== 5. 한 번 더 누르고 앱 끄기 → 종료 전 저장"
curl -s -o /dev/null -A "$UA" -X POST "$BASE/api/v1/usage/tab?code=all"
stop_app
grep '사용 지표 — 종료 전' build/check-app.log | tail -1 | sed 's/^.*사용 지표/사용 지표/' | tee -a "$OUT"

log "== 6. DB 의 오늘 칸 (tab/all 이 2 여야 함: 4번 조회 때 1 + 종료 전 저장 1)"
echo "SELECT stat_date, metric, dim, cnt FROM usage_daily WHERE stat_date = CURDATE() ORDER BY metric, dim;" | db | tee -a "$OUT"

log "== 끝 ($(date '+%H:%M:%S')). 결과: $OUT"
