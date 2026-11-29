#!/usr/bin/env bash
# 운영 로그 보존 · 컨테이너 출력 자르기 확인 (12/18). 서버에서 바꾸는 것은 없다(읽기만).
#
# 사용 (맥, 휴대폰 핫스팟 — 서버 SSH):  bash scripts/check-logs-server.sh   (약 20초)
#   "컨테이너를 다시 만들어도 이전 로그가 남는다" 는 두 수의 차이로 본다.
#     · 서버 ~/policy/logs/app.log 의 기동 줄 — 파일이라 컨테이너가 바뀌어도 쌓인다
#     · docker logs 의 기동 줄 수          — 지금 컨테이너 것만 있어 항상 1
#   12/18 에는 설정 반영(up -d)과 CD 배포가 각각 컨테이너를 새로 만들었으므로 파일 쪽이 2 이상이어야 한다.
#   기동 줄의 "in N seconds" 는 배포 한 번에 앱이 멈춰 있는 시간의 대부분이다.
#   결과는 화면과 build/check-logs-server.txt 에 남는다.
set -uo pipefail
cd "$(dirname "$0")/.."

OUT=build/check-logs-server.txt
APP=(-i "$HOME/.ssh/oracle-app.key" ubuntu@161.33.139.178)
DB=(-i "$HOME/.ssh/oracle-db.key" ubuntu@168.110.46.199)
mkdir -p build
: > "$OUT"
log() { echo "$*" | tee -a "$OUT"; }
app() { ssh -n "${APP[@]}" "$1" 2>&1 | tee -a "$OUT"; }
db() { ssh -n "${DB[@]}" "$1" 2>&1 | tee -a "$OUT"; }

log "== 1. 지금 상태 · 설정 ($(date '+%H:%M:%S'))"
app 'curl -s localhost:8080/health; echo'
app 'docker ps --format "{{.Names}} {{.RunningFor}}"'
app 'echo "LOGGING_FILE_NAME=$(docker exec policy-app printenv LOGGING_FILE_NAME)"'
app 'docker inspect --format "{{.Name}} {{json .HostConfig.LogConfig}}" policy-app policy-caddy'
db 'docker inspect --format "{{.Name}} {{json .HostConfig.LogConfig}}" policy-mysql'

log "== 2. 컨테이너를 다시 만들어도 이전 로그가 남는가"
app 'ls -la ~/policy/logs'
log "파일(~/policy/logs/app.log)의 기동 줄 — 2 줄 이상이어야 함:"
app 'grep "Started PolicyMatchApplication" ~/policy/logs/app.log | sed -E "s/^([^ ]+).*(in [0-9.]+ seconds).*/\1 기동 \2/"'
log "docker logs 의 기동 줄 수 — 지금 컨테이너 것만 (1 이어야 함):"
app 'docker logs policy-app 2>&1 | grep -c "Started PolicyMatchApplication"'

log "== 3. 크기"
app 'du -sh ~/policy/logs; df -h / | tail -1'
app 'sudo du -h $(docker inspect --format "{{.LogPath}}" policy-app policy-caddy)'
db 'sudo du -h $(docker inspect --format "{{.LogPath}}" policy-mysql); df -h / | tail -1'
log "== 끝 $(date '+%H:%M:%S'). 결과: $OUT"
