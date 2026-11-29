#!/usr/bin/env bash
# 매칭 결과 캐시 Before / After 측정 (12/17, D-027). 11/22 After ③ 과 같은 방법으로 운영(chajaga.com)을 잰다.
#
# 사용 (맥, 휴대폰 핫스팟 — 서버 SSH 가 필요하다):  bash scripts/measure-cache.sh before   또는   after
#   먼저 앱 서버의 검색 요청 제한을 올려 둬야 한다(RATELIMIT_MATCH_PER_MINUTE). 1분 20번이면 측정이 429 에 막힌다.
#   약 5분 걸린다. 도중에 창을 닫거나 같은 명령을 다시 붙여 넣지 않는다(결과 파일을 덮어쓴다).
#   결과는 화면과 build/perf-<before|after>.txt 에 남는다(build/ 는 리포에 올라가지 않음).
#
# 순서: 조건 점검(/health) → 맥 매칭 30회 → 서버 안 매칭 30회 → 응답 건수 · 크기
#       → k6 같은 조건 1 · 5 · 10명(각 30초, 서버 두 대 vmstat) → k6 섞인 조건 5명(30초) → 캐시 상태(After)
set -uo pipefail
cd "$(dirname "$0")/.."

LABEL="${1:?사용: bash scripts/measure-cache.sh before|after}"
OUT="build/perf-$LABEL.txt"
URL=https://chajaga.com
APP=(-i "$HOME/.ssh/oracle-app.key" ubuntu@161.33.139.178)
DB=(-i "$HOME/.ssh/oracle-db.key" ubuntu@168.110.46.199)
mkdir -p build
: > "$OUT"
log() { echo "$*" | tee -a "$OUT"; }
cache_stats() {
  ssh -n "${APP[@]}" "cd ~/policy && grep '^ADMIN_TOKEN=' .env | sed 's/^ADMIN_TOKEN=/X-Admin-Token: /' | curl -s -H @- localhost:8080/api/v1/admin/match-cache" | tee -a "$OUT"
  echo | tee -a "$OUT"
}

if ! docker info > /dev/null 2>&1; then
  echo "Docker 가 꺼져 있습니다(k6 를 Docker 로 돌린다). Docker Desktop 을 켠 뒤 다시 하십시오."
  exit 1
fi
log "== $LABEL $(date '+%Y-%m-%d %H:%M:%S')"
curl -s -m 5 "$URL/health" | tee -a "$OUT"; echo | tee -a "$OUT"
LIMIT=$(ssh -n "${APP[@]}" 'docker exec policy-app printenv RATELIMIT_MATCH_PER_MINUTE' 2>/dev/null)
log "검색 요청 제한(1분): ${LIMIT:-없음(기본 20)}"
if [ -z "$LIMIT" ] || [ "$LIMIT" -lt 1000 ]; then
  log "제한이 낮아 측정이 429 에 막힙니다. 앱 서버에서 제한을 먼저 올리십시오."
  exit 1
fi

log "== 1. 조건 점검 /health (맥, 30회)"
bash scripts/measure.sh "$URL/health" | tee -a "$OUT"
log "== 2. 매칭 25세 · 서울 (맥, 30회, 요청마다 새 연결)"
bash scripts/measure.sh "$URL/api/v1/policies/match" scripts/match-25-seoul.json | tee -a "$OUT"
log "== 3. 매칭 25세 · 서울 (앱 서버 안 localhost, 30회 — 앱 + DB 만)"
ssh -n "${APP[@]}" 'bash ~/perf/measure.sh http://localhost:8080/api/v1/policies/match ~/perf/match-25-seoul.json' | tee -a "$OUT"
log "== 4. 응답 건수 · 크기"
curl -s -H 'Content-Type: application/json' --data-binary @scripts/match-25-seoul.json "$URL/api/v1/policies/match" \
  | python3 -c 'import json,sys; b=sys.stdin.buffer.read(); print("count", json.loads(b)["count"], "· 압축 전", len(b), "바이트")' | tee -a "$OUT"
log "캐시 상태 (k6 전)"; cache_stats

log "== 5. k6 같은 조건(25세 · 서울) 1 · 5 · 10명, 각 30초 + vmstat 5초 (DB · 앱)"
ssh -n "${DB[@]}" 'vmstat -t 5 32' > "build/vmstat-db-$LABEL.txt" &
ssh -n "${APP[@]}" 'vmstat -t 5 32' > "build/vmstat-app-$LABEL.txt" &
sleep 10
for n in 1 5 10; do
  log "----- 동시 ${n}명 ($(date '+%H:%M:%S'))"
  docker run --rm -i grafana/k6 run --quiet --vus "$n" --duration 30s - < scripts/load-match.js 2>&1 \
    | grep -E 'http_req_duration|http_reqs|http_req_failed|checks|data_received' | tee -a "$OUT"
done
wait
log "-- vmstat DB"; cat "build/vmstat-db-$LABEL.txt" | tee -a "$OUT"
log "-- vmstat 앱"; cat "build/vmstat-app-$LABEL.txt" | tee -a "$OUT"
log "캐시 상태 (같은 조건 뒤)"; cache_stats

log "== 6. k6 섞인 조건(나이 19 ~ 39 × 시도 16) 5명, 30초 + vmstat"
ssh -n "${DB[@]}" 'vmstat -t 5 9' > "build/vmstat-db-mixed-$LABEL.txt" &
ssh -n "${APP[@]}" 'vmstat -t 5 9' > "build/vmstat-app-mixed-$LABEL.txt" &
sleep 5
docker run --rm -i -e SCENARIO=mixed grafana/k6 run --quiet --vus 5 --duration 30s - < scripts/load-match.js 2>&1 \
  | grep -E 'http_req_duration|http_reqs|http_req_failed|checks|data_received' | tee -a "$OUT"
wait
log "-- vmstat DB (섞인 조건)"; cat "build/vmstat-db-mixed-$LABEL.txt" | tee -a "$OUT"
log "-- vmstat 앱 (섞인 조건)"; cat "build/vmstat-app-mixed-$LABEL.txt" | tee -a "$OUT"
log "캐시 상태 (섞인 조건 뒤)"; cache_stats

log "== 끝 $(date '+%H:%M:%S'). 결과: $OUT"
