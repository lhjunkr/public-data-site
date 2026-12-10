#!/usr/bin/env bash
set -euo pipefail

TAG="${1:?사용법: ./deploy.sh <이미지 태그>}"
if [[ ! "$TAG" =~ ^[A-Za-z0-9._-]+$ ]]; then
  echo "잘못된 태그: $TAG"
  exit 1
fi

cd "$(dirname "$0")"

# /health 200 을 기다리는 최대 시간(초).
# 기동 실측: 12/18 약 43초 · 12/10 81초. 기동 중 DB 연결이 실패해 한 번 다시 뜨면 약 140초(docs/operations-log.md 12/10).
WAIT_SECONDS=180

PREV=$(grep '^APP_TAG=' .env | cut -d= -f2)
echo "배포 시작: ${PREV} -> ${TAG}"

sed -i "s|^APP_TAG=.*|APP_TAG=${TAG}|" .env
docker compose pull -q app
docker compose up -d app

START=$(date +%s)
CODE=000
while (( $(date +%s) - START < WAIT_SECONDS )); do
  CODE=$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 localhost:8080/health || true)
  if [[ "$CODE" == "200" ]]; then
    echo "배포 성공: ${TAG} ($(( $(date +%s) - START ))초)"
    exit 0
  fi
  sleep 5
done

# 실패 원인을 Actions 화면에서 바로 보이게 한다. 리포가 공개라 Actions 로그도 공개이므로
# 앱 로그 전체가 아니라 오류 줄만, IP 모양은 가려서 보여 준다.
echo "배포 실패: ${WAIT_SECONDS}초 안에 /health 200 없음 (마지막 응답 ${CODE} — 000: 앱이 아직 안 뜸 · 503: 앱은 떴지만 DB 연결 실패)"
echo "앱 재시작 횟수: $(docker inspect policy-app --format '{{.RestartCount}}' 2>/dev/null || echo '?')"
echo "--- 앱 오류 줄 (최근 10줄) ---"
docker compose logs --no-color --tail 300 app 2>/dev/null \
  | grep -E "ERROR|Caused by" \
  | sed -E 's/[0-9]{1,3}(\.[0-9]{1,3}){3}/x.x.x.x/g' \
  | tail -10 || true
echo "되돌리기: ./deploy.sh ${PREV}"
exit 1
