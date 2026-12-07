#!/usr/bin/env bash
# 운영에서 카카오 로그인 · 관리자 화면 · 알림 구독을 켠다 (12/30 출시 설정, docs/release-checklist.md 0장).
#
# 사용 (맥, 휴대폰 핫스팟 — 서버 SSH):  bash scripts/enable-login-subscribe.sh   (약 2분)
#   1) 맥 .env 의 카카오 값 4개가 있는지 본다(값은 찍지 않고 길이만).
#   2) Resend 운영용 키를 묻는다(붙여 넣고 Enter, 화면에 안 보임). 맥 .env 의 RESEND_API_KEY 는 로컬용이라 쓰지 않는다.
#   3) 리포의 deploy/app/docker-compose.yml 과 서버 파일의 설정 줄(주석 제외)을 비교한다.
#      서버에만 있는 설정 줄이 있으면 아무것도 바꾸지 않고 멈춘다. 서버 .env 에 같은 키가 이미 있으면 이름 · 길이만 보여 준다.
#   4) 서버 compose · .env 를 백업하고 compose 교체 → .env 에서 같은 키의 기존 줄을 지우고 5줄 추가
#      (다시 실행해도 키가 두 번 들어가지 않는다. 값은 SSH 로 바로 보내 화면 · 명령 기록에 남지 않음).
#   5) docker compose up -d app (약 45초 점검 화면) → /health · 관리자 회원번호 · 로그인 · 구독 상태를 찍는다.
# 되돌리기(서버): cp docker-compose.yml.bak-<시각> docker-compose.yml · cp -p .env.bak-<시각> .env → docker compose up -d app
set -euo pipefail
cd "$(dirname "$0")/.."

KEY="$HOME/.ssh/oracle-app.key"
HOST=ubuntu@161.33.139.178
STAMP=$(date +%m%d-%H%M)

echo "== 1. 맥 .env 의 카카오 값 (길이만)"
LINES=""
for k in KAKAO_CLIENT_ID KAKAO_CLIENT_SECRET KAKAO_ADMIN_KEY ADMIN_KAKAO_MEMBER_NOS; do
  v=$(grep "^$k=" .env | head -n 1 | cut -d= -f2- || true)
  if [ -z "$v" ]; then echo "맥 .env 에 $k 값이 없습니다. 아무것도 바꾸지 않고 멈춥니다."; exit 1; fi
  echo "$k ${#v}자"
  LINES="${LINES}${k}=${v}"$'\n'
done

echo "== 2. Resend 운영용 키"
read -rs -p "Resend 운영용 키를 붙여 넣고 Enter (화면에 안 보임): " RESEND
echo
case "$RESEND" in
  re_*) echo "RESEND_API_KEY ${#RESEND}자" ;;
  *) echo "re_ 로 시작하지 않습니다. 아무것도 바꾸지 않고 멈춥니다."; exit 1 ;;
esac
LINES="${LINES}RESEND_API_KEY=${RESEND}"$'\n'
unset RESEND

echo "== 3. 서버 확인 (아직 바꾸지 않음)"
scp -q -i "$KEY" deploy/app/docker-compose.yml "$HOST:/tmp/docker-compose.yml"
ssh -i "$KEY" "$HOST" 'bash -s' <<'CHECK'
cd ~/policy
strip() { sed -e '/^[[:space:]]*#/d' -e 's/[[:space:]]#.*$//' -e 's/[[:space:]]*$//' -e '/^$/d' "$1"; }
echo "-- 설정 줄 차이 (< 서버에만 · > 리포에만, 주석 제외)"
diff <(strip docker-compose.yml) <(strip /tmp/docker-compose.yml) || true
if diff <(strip docker-compose.yml) <(strip /tmp/docker-compose.yml) | grep -q '^<'; then
  echo "서버에만 있는 설정 줄이 있습니다. 아무것도 바꾸지 않고 멈춥니다."
  exit 1
fi
echo "-- 서버 .env 에 이미 있는 같은 키 (이름 · 길이, 4단계에서 맥 값으로 교체)"
awk -F= '/^(KAKAO_CLIENT_ID|KAKAO_CLIENT_SECRET|KAKAO_ADMIN_KEY|ADMIN_KAKAO_MEMBER_NOS|RESEND_API_KEY)=/{print "  " $1, length($2) "자"}' .env
echo "확인 통과"
CHECK

echo "== 4. compose 교체 · 키 추가"
ssh -i "$KEY" "$HOST" "cd ~/policy && cp docker-compose.yml docker-compose.yml.bak-$STAMP && cp /tmp/docker-compose.yml docker-compose.yml && echo 'compose 교체 (백업 docker-compose.yml.bak-$STAMP)'"
# .env 마지막 줄에 줄바꿈이 없으면 먼저 붙인다(없으면 첫 키가 앞 줄 끝에 이어 붙는다)
printf '%s' "$LINES" | ssh -i "$KEY" "$HOST" "f=~/policy/.env; cp -p \$f \$f.bak-$STAMP && sed -i -E '/^(KAKAO_CLIENT_ID|KAKAO_CLIENT_SECRET|KAKAO_ADMIN_KEY|ADMIN_KAKAO_MEMBER_NOS|RESEND_API_KEY)=/d' \$f && { [ -n \"\$(tail -c 1 \$f)\" ] && echo >> \$f; cat >> \$f; } && echo '.env 백업(.env.bak-$STAMP) · 같은 키 기존 줄 삭제 · 5줄 추가'"
unset LINES

echo "== 5. 반영 (앱 재시작 — 약 45초 동안 점검 화면)"
ssh -i "$KEY" "$HOST" 'bash -s' <<'APPLY'
cd ~/policy
docker compose up -d app 2>&1 | tail -n 2
for i in $(seq 1 30); do
  curl -fs localhost:8080/health >/dev/null 2>&1 && break
  sleep 5
done
echo "-- 상태"
curl -s localhost:8080/health; echo
docker logs policy-app 2>&1 | grep "관리자 카카오 회원번호" | tail -n 1 | sed -E 's/^.* : //'
curl -s localhost:8080/api/v1/me; echo
curl -s localhost:8080/api/v1/subscriptions/available; echo
echo "-- 서버 .env 키 길이"
awk -F= '/^(KAKAO_CLIENT_ID|KAKAO_CLIENT_SECRET|KAKAO_ADMIN_KEY|ADMIN_KAKAO_MEMBER_NOS|RESEND_API_KEY)=/{print $1, length($2)}' .env
APPLY
echo '== 끝. 기대: "status":"UP" · 관리자 카카오 회원번호 1개 설정됨 · "loginAvailable":true · {"available":true}'
