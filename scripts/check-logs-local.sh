#!/usr/bin/env bash
# 로그 파일 · 알림 시험 로컬 확인 (12/18): 테스트 → 파일 로그를 켠 앱을 두 번 띄움 → 기동 줄이 2개 남는지 → 알림 시험 API → 앱 종료
#
# 사용: 리포 폴더에서  bash scripts/check-logs-local.sh   (약 3분)
#   먼저 Docker(MySQL)가 떠 있어야 하고, 8080 에 다른 앱이 없어야 한다.
#   로컬은 .env 에 ALERT_WEBHOOK_URL 이 없어 실제로 디스코드에 보내지 않는다(요청이 받아지는지만 본다).
#   결과는 화면과 build/check-logs.txt 에 남는다. 로그 파일은 build/logs/ (리포에 올라가지 않음).
set -uo pipefail
cd "$(dirname "$0")/.."

OUT=build/check-logs.txt
BASE=http://127.0.0.1:8080
APP=""
mkdir -p build
: > "$OUT"
log() { echo "$*" | tee -a "$OUT"; }
start_app() {
  LOGGING_FILE_NAME=build/logs/app.log java -jar "$JAR" > build/check-app.log 2>&1 &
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
  log "Docker 가 꺼져 있습니다. Docker Desktop 을 켜고(open -a Docker) docker compose up -d 부터 다시 하십시오."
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
rm -rf build/logs

log "== 2. 파일 로그 켜고 앱 두 번 띄우기 (컨테이너를 다시 만드는 것과 같은 상황)"
start_app; stop_app
start_app
log "기동 줄 수 (2 여야 함): $(grep -c 'Started PolicyMatchApplication' build/logs/app.log)"
ls -la build/logs | tee -a "$OUT"

log "== 3. 알림 시험 API"
grep '^ADMIN_TOKEN=' .env | sed 's/^ADMIN_TOKEN=/X-Admin-Token: /' \
  | curl -sS -m 10 -X POST -H @- "$BASE/api/v1/admin/alert-test" | tee -a "$OUT"; echo | tee -a "$OUT"
log "토큰 없이 (401 이어야 함): $(curl -s -o /dev/null -w '%{http_code}' -X POST "$BASE/api/v1/admin/alert-test")"
stop_app

log "== 끝 ($(date '+%H:%M:%S')). 결과: $OUT"
