#!/usr/bin/env bash
# 정렬 · 마감 배지 · 나이 무관 배지 로컬 확인 (12/20, D-033)
#   1. DB: 온통청년의 "마감일 없음"이 정말 상시인지 원본 신청기간 구분(aplyPrdSeCd)으로 확인
#   2. 테스트 전체
#   3. 앱을 띄워 온통청년 정규화 1번(V12 apply_period_cd 채우기) → 25세 · 서울 검색 → 배지 종류별 · 출처별 건수 · 응답 크기 · 두 정렬의 앞 5건
#
# 사용: 리포 폴더에서  bash scripts/check-sort-local.sh   (약 3분)
#   먼저 Docker(MySQL)가 떠 있어야 하고, 8080 에 다른 앱이 없어야 한다.
#   결과는 화면과 build/check-sort.txt 에 남는다. 화면(브라우저) 확인은 이 스크립트가 끝난 뒤 따로 한다.
#   로컬 DB 의 온통청년 정규화를 한 번 돌린다(마지막 성공 수집 원본으로 다시 쓰기, 멱등). 운영 DB 와는 상관없다.
set -uo pipefail
cd "$(dirname "$0")/.."

OUT=build/check-sort.txt
BASE=http://127.0.0.1:8080
UA="Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
TODAY=$(TZ=Asia/Seoul date +%F)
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

log "== 1. 온통청년 마감일 없음 = 상시인가 (검색 대상: 활성 · 마감 전, 오늘 $TODAY)"
log "   aplyPrdSeCd: 0057001 특정기간 · 0057002 상시 · 0057003 마감. '마감일 없음'이 모두 0057002 이면 '상시' 배지가 맞다"
db <<'SQL' | tee -a "$OUT"
SELECT IF(p.apply_end_date IS NULL, 'no_end_date', 'has_end_date') AS end_date,
       COALESCE(JSON_UNQUOTE(JSON_EXTRACT(r.raw_json, '$.aplyPrdSeCd')), '(no key)') AS aplyPrdSeCd,
       COUNT(*) AS cnt
FROM policy p
JOIN policy_raw r ON r.source = p.source AND r.policy_no = p.policy_no
WHERE p.source = 'youth' AND p.active = TRUE
  AND (p.apply_end_date IS NULL OR p.apply_end_date >= CURDATE())
GROUP BY 1, 2
ORDER BY 1, 3 DESC;
SQL

log ""
log "== 2. 테스트 ($(date '+%H:%M:%S'))"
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

log ""
log "== 3. 앱 띄우기 → 온통청년 정규화 ($(date '+%H:%M:%S'))"
start_app
grep '^ADMIN_TOKEN=' .env | sed 's/^ADMIN_TOKEN=/X-Admin-Token: /' \
  | curl -sS -m 170 -X POST -H @- "$BASE/api/v1/admin/normalize?source=youth" | tee -a "$OUT"
echo | tee -a "$OUT"
db <<'SQL' | tee -a "$OUT"
SELECT COALESCE(apply_period_cd, '(null)') AS apply_period_cd, COUNT(*) AS cnt
FROM policy
WHERE source = 'youth' AND active = TRUE AND apply_end_date IS NULL
GROUP BY 1 ORDER BY 1;
SQL

log ""
log "== 4. 25세 · 서울 검색 ($(date '+%H:%M:%S'))"
curl -sS -m 30 -A "$UA" -H 'Content-Type: application/json' -d '{"age":25,"sido":"11"}' \
  "$BASE/api/v1/policies/match" -o build/check-sort-match.json
python3 - "$TODAY" build/check-sort-match.json <<'PY' | tee -a "$OUT"
import collections, datetime, gzip, json, sys

today = datetime.date.fromisoformat(sys.argv[1])
raw = open(sys.argv[2], "rb").read()
data = json.loads(raw)
ps = data["policies"]
print(f"건수 {data['count']} · 응답 {len(raw):,}바이트 · gzip {len(gzip.compress(raw)):,}바이트")

def badge(p):
    start, end = p.get("applyStartDate"), p.get("applyEndDate")
    if start and datetime.date.fromisoformat(start) > today:
        return "접수 예정"
    if end is None:
        return "기간 확인" if p.get("periodNeedsCheck") else "상시"
    d = (datetime.date.fromisoformat(end) - today).days
    if d < 0:
        return "마감(지남)"
    if d == 0:
        return "오늘 마감"
    return "D-1~7" if d <= 7 else "D-8 이상"

cols = ["건수", "나이 무관", "접수 예정", "오늘 마감", "D-1~7", "D-8 이상", "상시", "기간 확인", "마감(지남)"]
by = collections.OrderedDict()
for p in ps:
    c = by.setdefault(p.get("source") or "youth", collections.Counter())
    c["건수"] += 1
    c[badge(p)] += 1
    if p.get("ageFree"):
        c["나이 무관"] += 1
total = collections.Counter()
for c in by.values():
    total.update(c)
print("| 출처 | " + " | ".join(cols) + " |")
print("|---" * (len(cols) + 1) + "|")
for name, c in list(by.items()) + [("합계", total)]:
    print(f"| {name} | " + " | ".join(str(c[k]) for k in cols) + " |")

wrong_age = [p["id"] for p in ps if p.get("ageFree") and p.get("source") not in ("youth", "kstartup")]
print(f"나이 칸이 없는 출처의 나이 무관: {len(wrong_age)}건 (0 이어야 함)")

key = lambda p: p.get("applyEndDate") or "9999-12-31"
others = [p for p in ps if p.get("source") not in (None, "youth")]
ends = [key(p) for p in others]
print(f"조회수가 없는 공고형 {len(others)}건이 서버 순서에서 마감일 순인가: {ends == sorted(ends)}")

def short(p):
    return f"{(p.get('source') or 'youth'):8} {badge(p):7} {p.get('applyEndDate') or '-':10} {p['title'][:28]}"
print("인기순 앞 5 (서버 순서):")
for p in ps[:5]:
    print("  " + short(p))
print("마감 임박순 앞 5 (화면과 같은 안정 정렬):")
for p in sorted(ps, key=key)[:5]:
    print("  " + short(p))
PY
stop_app
log ""
log "끝 ($(date '+%H:%M:%S')) → build/check-sort.txt"
