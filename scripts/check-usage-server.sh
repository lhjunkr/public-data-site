#!/usr/bin/env bash
# 운영 사용 지표 확인 (12/19). 설정은 바꾸지 않는다 — 다만 관리 API 조회가 메모리에 있던 값을 먼저 DB 에 쓴다.
#
# 사용 (맥, 휴대폰 핫스팟 — 서버 SSH):  bash scripts/check-usage-server.sh   (약 10초)
#   1. 앱 상태  2. 관리 API (최근 2일, 날짜별 지표)  3. DB 서버에서 usage_daily 를 직접 — 날짜 · 지표별 칸 수와 합계
#   "하루치 지표가 DB 에 쌓임"은 3번에 어제 날짜 줄이 남아 있고 오늘 날짜 줄이 늘어나는 것으로 본다.
#   결과는 화면과 build/check-usage-server.txt 에 남는다.
set -uo pipefail
cd "$(dirname "$0")/.."

OUT=build/check-usage-server.txt
APP=(-i "$HOME/.ssh/oracle-app.key" ubuntu@161.33.139.178)
DB=(-i "$HOME/.ssh/oracle-db.key" ubuntu@168.110.46.199)
mkdir -p build
: > "$OUT"
log() { echo "$*" | tee -a "$OUT"; }
app() { ssh -n "${APP[@]}" "$1" 2>&1 | tee -a "$OUT"; }
sql() { printf '%s\n' "$1" | ssh "${DB[@]}" "docker exec -i policy-mysql sh -c 'exec mysql --default-character-set=utf8mb4 -t \"\$MYSQL_DATABASE\"'" 2>&1 | tee -a "$OUT"; }

log "== 1. 앱 ($(date '+%Y-%m-%d %H:%M:%S'))"
app 'curl -s localhost:8080/health; echo'

log "== 2. 관리 API — 최근 2일 (조회하면서 메모리 → DB)"
app "cd ~/policy && grep '^ADMIN_TOKEN=' .env | sed 's/^ADMIN_TOKEN=/X-Admin-Token: /' | curl -s -m 10 -H @- 'localhost:8080/api/v1/admin/usage?days=2'; echo"

log "== 3. DB — 날짜 · 지표별 칸 수와 합계"
sql "SELECT version, description, success FROM flyway_schema_history WHERE version = '11';
SELECT stat_date, metric, COUNT(*) AS cells, SUM(cnt) AS total
FROM usage_daily GROUP BY stat_date, metric ORDER BY stat_date DESC, metric;"

log "== 끝 $(date '+%H:%M:%S'). 결과: $OUT"
