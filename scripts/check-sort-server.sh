#!/usr/bin/env bash
# 정렬 · 배지 운영 확인 (12/20, D-033). 머지 → CD 배포가 끝난 뒤 한 번 실행한다.
#   1. 앱 상태(버전) · Flyway V12   2. 온통청년 정규화 1번 — V12 apply_period_cd 를 채운다(04:10 자동 갱신을 기다리지 않음, 멱등)
#   3. DB 서버에서 apply_period_cd 분포   4. https://chajaga.com 25세 · 서울 → 출처별 배지 건수
#
# 사용 (맥, 휴대폰 핫스팟 — 서버 SSH):  bash scripts/check-sort-server.sh   (약 2분, 대부분 정규화)
#   4번 검색은 curl 기본 User-Agent 로 보낸다 → 사용 지표(12/19)에서 '사람 아님'으로 따로 세져 검색 수가 부풀지 않는다.
#   결과는 화면과 build/check-sort-server.txt 에 남는다.
set -uo pipefail
cd "$(dirname "$0")/.."

OUT=build/check-sort-server.txt
APP=(-i "$HOME/.ssh/oracle-app.key" ubuntu@161.33.139.178)
DB=(-i "$HOME/.ssh/oracle-db.key" ubuntu@168.110.46.199)
TODAY=$(TZ=Asia/Seoul date +%F)
mkdir -p build
: > "$OUT"
log() { echo "$*" | tee -a "$OUT"; }
app() { ssh -n "${APP[@]}" "$1" 2>&1 | tee -a "$OUT"; }
sql() { printf '%s\n' "$1" | ssh "${DB[@]}" "docker exec -i policy-mysql sh -c 'exec mysql --default-character-set=utf8mb4 -t \"\$MYSQL_DATABASE\"'" 2>&1 | tee -a "$OUT"; }

log "== 1. 앱 · Flyway V12 ($(date '+%Y-%m-%d %H:%M:%S'))"
app 'curl -s localhost:8080/health; echo'
sql "SELECT version, description, success, installed_on FROM flyway_schema_history WHERE version = '12';"

log "== 2. 온통청년 정규화 ($(date '+%H:%M:%S'))"
app "cd ~/policy && grep '^ADMIN_TOKEN=' .env | sed 's/^ADMIN_TOKEN=/X-Admin-Token: /' | curl -s -m 170 -X POST -H @- 'localhost:8080/api/v1/admin/normalize?source=youth'; echo"

log "== 3. DB — apply_period_cd (온통청년 활성 · 마감일 없음)"
sql "SELECT COALESCE(apply_period_cd, '(null)') AS apply_period_cd, COUNT(*) AS cnt
FROM policy WHERE source = 'youth' AND active = TRUE AND apply_end_date IS NULL GROUP BY 1 ORDER BY 1;"

log "== 4. chajaga.com 25세 · 서울 ($(date '+%H:%M:%S'))"
curl -sS -m 30 --compressed -H 'Content-Type: application/json' -d '{"age":25,"sido":"11"}' \
  https://chajaga.com/api/v1/policies/match -o build/check-sort-server-match.json
python3 - "$TODAY" build/check-sort-server-match.json <<'PY' | tee -a "$OUT"
import collections, datetime, json, sys

today = datetime.date.fromisoformat(sys.argv[1])
raw = open(sys.argv[2], "rb").read()
data = json.loads(raw)
ps = data["policies"]
print(f"건수 {data['count']} · 응답(압축 풀기 후) {len(raw):,}바이트")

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
missing = [k for k in ("applyStartDate", "applyEndDate", "ageFree", "periodNeedsCheck") if ps and k not in ps[0]]
print("응답에 없는 새 칸:", missing or "없음")
PY

log "== 끝 $(date '+%H:%M:%S'). 결과: $OUT"
