#!/usr/bin/env bash
# 출시 전 점검 — 서버 안쪽을 확인한다. docs/release-checklist.md 의 '자동 · 서버' 항목. 서버에서 바꾸는 것은 없다(읽기만).
#
# 사용 (맥, 휴대폰 핫스팟 — 서버 SSH):  bash scripts/release-check-server.sh   (약 30초)
#   비밀값은 찍지 않는다(설정됐는지만). 관리 API 는 서버 안에서 .env 의 토큰으로 부르고 토큰은 화면에 나오지 않는다.
#   결과는 화면과 build/release-check-server.txt 에 남는다. 판정은 docs/release-checklist.md 의 기대값과 맞춰 본다.
set -uo pipefail
cd "$(dirname "$0")/.."

OUT=build/release-check-server.txt
APP=(-i "$HOME/.ssh/oracle-app.key" ubuntu@161.33.139.178)
DB=(-i "$HOME/.ssh/oracle-db.key" ubuntu@168.110.46.199)
mkdir -p build
: > "$OUT"
echo "== 서버 점검 $(date '+%F %T')" | tee -a "$OUT"

ssh "${APP[@]}" 'bash -s' <<'APP' 2>&1 | tee -a "$OUT"
T=$(TZ=Asia/Seoul date +%F)
LOG=~/policy/logs/app.log
echo "== S1. 앱 서버 — 컨테이너 · 상태 · 자원"
docker ps --format '{{.Names}}  {{.Status}}'
curl -s localhost:8080/health; echo
df -h / | tail -n 1
free -m | sed -n 2p

echo "== S2. 운영 설정 — 켜진 기능 (값은 찍지 않음)"
for k in KAKAO_CLIENT_ID KAKAO_CLIENT_SECRET KAKAO_ADMIN_KEY ADMIN_KAKAO_MEMBER_NOS RESEND_API_KEY ALERT_WEBHOOK_URL DATA_GO_KR_KEY ADMIN_TOKEN; do
  if [ -n "$(docker exec policy-app printenv "$k" 2>/dev/null)" ]; then echo "$k 설정됨"; else echo "$k 비어 있음"; fi
done

echo "== S3. 오늘($T) 새벽 예약 작업 — 앱 로그"
grep -E "매일 갱신|의견 이메일 보관|확인 안 된 구독|주간 요약" "$LOG" | sed -E 's/^(.{19}).* : /\1  /'

echo "== S4. 오늘 앱 로그의 ERROR · WARN"
echo "ERROR $(grep -c ' ERROR ' "$LOG") · WARN $(grep -c ' WARN ' "$LOG")"
grep ' ERROR ' "$LOG" | tail -n 3 | cut -c1-220

echo "== S5. 출처별 매일 갱신 — 관리 API (서버 안에서 호출)"
J=$(curl -s localhost:8080/api/v1/admin/sources -H "X-Admin-Token: $(grep '^ADMIN_TOKEN=' ~/policy/.env | cut -d= -f2-)")
if command -v python3 >/dev/null; then
  printf '%s' "$J" | python3 -c '
import json, sys
d = json.load(sys.stdin)
print("실행 중:", d["running"])
for s in d["sources"]:
    r = s["lastRun"] or {}
    print(s["code"].ljust(9), "보임", s["shownPolicies"], "· 숨김", s["hiddenPolicies"], "· 마지막 성공", s["lastSuccessAt"], "· 최근 실행", r.get("status"), r.get("startedAt"))
'
else
  printf '%s' "$J" | head -c 1500; echo
fi

echo "== S6. 앱 서버 쪽 백업 사본 (최근 3개 · 개수)"
ls -1 ~/backups/db | tail -n 3
echo "개수 $(ls -1 ~/backups/db | wc -l)"
APP

ssh "${DB[@]}" 'bash -s' <<'DB' 2>&1 | tee -a "$OUT"
echo "== S7. DB 서버 — 컨테이너 · 자원 · 바이너리 로그 보관"
docker ps --format '{{.Names}}  {{.Status}}'
df -h / | tail -n 1
free -m | sed -n 2p
echo "binlog_expire_logs_seconds $(docker exec policy-mysql mysql -N -e 'SELECT @@binlog_expire_logs_seconds' 2>/dev/null)"

echo "== S8. 백업 — 기록 · 예약 · 외부 사본"
tail -n 3 ~/policy/backup.log
crontab -l | grep -v '^#'
echo "외부 사본(최근 3개):"
rclone lsl offsite:db 2>/dev/null | sort -k2,3 | tail -n 3
echo "외부 사본 개수 $(rclone lsf offsite:db 2>/dev/null | wc -l)"
DB
