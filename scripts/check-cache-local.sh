#!/usr/bin/env bash
# 매칭 결과 캐시 로컬 확인 (12/17): 테스트 → 캐시 끈 앱으로 30회 → 캐시 켠 앱으로 30회
#   → 같은 조건 두 번째 요청이 DB 없이 나가는지(캐시 상태) → 같은 소득 구간 → 정규화 완료 시 비워지는지 → 앱 종료
#
# 사용: 리포 폴더에서  bash scripts/check-cache-local.sh   (약 4분)
#   먼저 Docker(MySQL)가 떠 있어야 하고, 8080 에 다른 앱이 없어야 한다(앱 창의 bootRun 은 Ctrl+C 로 끈다).
#   검색 요청 제한은 이 실행에만 명령줄 인자로 올린다(30회 측정이 1분 20번에 막히지 않게).
#   결과는 화면과 build/check-cache.txt 에 남는다(build/ 는 리포에 올라가지 않음).
set -uo pipefail
cd "$(dirname "$0")/.."

OUT=build/check-cache.txt
BASE=http://127.0.0.1:8080
APP=""
mkdir -p build
: > "$OUT"
log() { echo "$*" | tee -a "$OUT"; }
token() { grep '^ADMIN_TOKEN=' .env | sed 's/^ADMIN_TOKEN=/X-Admin-Token: /'; }
stats() { token | curl -sS -m 10 -H @- "$BASE/api/v1/admin/match-cache" | tee -a "$OUT"; echo | tee -a "$OUT"; }
match() { curl -sS -m 30 -o /dev/null -w "%{http_code} %{time_total}s\n" -H 'Content-Type: application/json' -d "$1" "$BASE/api/v1/policies/match" | tee -a "$OUT"; }
start_app() {
  java -jar "$JAR" --ratelimit.match.per-minute=100000 "$@" > build/check-app.log 2>&1 &
  APP=$!
  for _ in $(seq 1 60); do
    curl -s -o /dev/null -m 2 "$BASE/health" && return 0
    sleep 1
  done
  log "앱이 60초 안에 뜨지 않았습니다 → build/check-app.log"; exit 1
}
stop_app() { if [ -n "$APP" ]; then kill "$APP" 2>/dev/null; wait "$APP" 2>/dev/null; APP=""; fi; }
trap 'stop_app' EXIT

if ! docker info > /dev/null 2>&1; then
  log "Docker 가 꺼져 있습니다. Docker Desktop 을 켜고(open -a Docker) 고래 아이콘이 멈춘 뒤 docker compose up -d 부터 다시 하십시오."
  exit 1
fi
if ! docker compose exec -T mysql mysqladmin ping --silent > /dev/null 2>&1; then
  log "MySQL 컨테이너가 응답하지 않습니다. docker compose up -d 뒤 10초쯤 기다렸다가 다시 하십시오."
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

log "== 2. 캐시 끔 — 매칭 25세 · 서울 30회 (로컬, 앱 + DB 만)"
start_app --match.cache.enabled=false
grep -E '매칭 결과 캐시' build/check-app.log | sed -E 's/^.*MatchResultCache *: //' | tee -a "$OUT"
bash scripts/measure.sh "$BASE/api/v1/policies/match" scripts/match-25-seoul.json | grep -E '응답 코드|SERVER|TOTAL|SIZE' | tee -a "$OUT"
stop_app

log "== 3. 캐시 켬 — 같은 30회 (첫 번째만 DB)"
start_app
grep -E '매칭 결과 캐시' build/check-app.log | sed -E 's/^.*MatchResultCache *: //' | tee -a "$OUT"
bash scripts/measure.sh "$BASE/api/v1/policies/match" scripts/match-25-seoul.json | grep -E '응답 코드|SERVER|TOTAL|SIZE' | tee -a "$OUT"
log "캐시 상태 (30회 뒤: hits 29 · misses 1 이어야 함)"; stats

log "== 4. 소득 구간 — 3,500 · 4,800 · 9,000만원 (25세 · 서울)"
match '{"age":25,"sido":"11","income":3500}'
match '{"age":25,"sido":"11","income":4800}'
match '{"age":25,"sido":"11","income":9000}'
log "캐시 상태 (3,500 과 4,800 사이에 상한이 없으면 두 번째는 적중)"; stats

log "== 5. 정규화 완료 → 비움 (K-Startup 정규화, 몇 초)"
token | curl -sS -m 120 -X POST -H @- "$BASE/api/v1/admin/normalize?source=kstartup" | tee -a "$OUT"; echo | tee -a "$OUT"
grep -E '매칭 결과 캐시 비움' build/check-app.log | sed -E 's/^.*MatchResultCache *: //' | tee -a "$OUT"
log "캐시 상태 (generation 1 · entries 0)"; stats
match '{"age":25,"sido":"11"}'
match '{"age":25,"sido":"11"}'
log "캐시 상태 (비운 뒤 첫 요청은 misses +1, 두 번째는 hits +1)"; stats

log "== 6. DB 의 소득 상한 경계값 개수 (구간 수 = 개수 + 1)"
docker compose exec -T mysql sh -c 'exec mysql --default-character-set=utf8mb4 -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" "$MYSQL_DATABASE" 2>/dev/null' <<'SQL' | tee -a "$OUT"
SELECT COUNT(DISTINCT earn_max_amt) AS thresholds, MIN(earn_max_amt) AS min_amt, MAX(earn_max_amt) AS max_amt
  FROM policy WHERE active = TRUE AND earn_cnd_se_cd = '0043002' AND earn_max_amt > 0;
SQL

log "== 끝 ($(date '+%H:%M:%S')). 결과: $OUT"
