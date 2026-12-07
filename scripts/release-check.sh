#!/usr/bin/env bash
# 출시 전 점검 — 바깥(인터넷)에서 운영 사이트를 확인한다. docs/release-checklist.md 의 '자동 · 바깥' 항목.
#
# 사용 (맥, 와이파이 그대로):  bash scripts/release-check.sh            (약 30초)
#   · 관리 토큰을 물으면 붙여 넣고 Enter(화면에 안 보임). 모르면 그냥 Enter → 관리 API 확인(F2)만 건너뛴다.
#   · ALERT=1 bash scripts/release-check.sh  → 디스코드 시험 알림 1건까지 보낸다(관리 토큰 필요). 디스코드에서 도착을 확인한다.
#   · RATE=1  bash scripts/release-check.sh  → 요청 제한(상세 조회 1분 30번)까지 본다. 이 맥의 IP 는 1분 동안 상세 조회가 막힌다.
#   · 로컬: BASE=http://localhost:8080 bash scripts/release-check.sh (주소 이동 · 인증서 · 압축은 운영에서만 의미가 있다)
#
# 읽기만 한다. 의견 · 구독 신청 · 즐겨찾기처럼 데이터를 만들거나 메일을 보내는 요청은 보내지 않는다(ALERT=1 의 디스코드 1건 제외).
# 요청은 curl 이름으로 가므로 사용 지표의 사람 수에 들어가지 않는다(UserAgents 가 curl 을 뺀다).
# 결과는 화면과 build/release-check.txt 에 남고, FAIL 이 하나라도 있으면 종료 코드 1.
set -u
cd "$(dirname "$0")/.."

BASE="${BASE:-https://chajaga.com}"
HOST="${BASE#*://}"
HTTPS=0; [ "${BASE#https://}" != "$BASE" ] && HTTPS=1
OUT=build/release-check.txt
mkdir -p build
: > "$OUT"
PASS=0
FAIL=0

say()   { echo "$*" | tee -a "$OUT"; }
ok()    { PASS=$((PASS + 1)); say "PASS  $1"; }
bad()   { FAIL=$((FAIL + 1)); say "FAIL  $1  — $2"; }
info()  { say "INFO  $1"; }
eq()    { if [ "$2" = "$3" ]; then ok "$1"; else bad "$1" "기대 $2 · 실제 $3"; fi; }
has()   { if printf '%s' "$2" | grep -qiF -- "$3"; then ok "$1"; else bad "$1" "'$3' 없음"; fi; }
hasnt() { if printf '%s' "$2" | grep -qiF -- "$3"; then bad "$1" "'$3' 있음"; else ok "$1"; fi; }
ge()    { if [ -n "${2:-}" ] && [ "$2" -ge "$3" ] 2>/dev/null; then ok "$1 ($2)"; else bad "$1" "기대 $3 이상 · 실제 ${2:-없음}"; fi; }

C=(curl -s --max-time 20)
code()     { "${C[@]}" -o /dev/null -w '%{http_code}' "$@"; }
headers()  { "${C[@]}" -D - -o /dev/null "$@"; }
post_json() { "${C[@]}" -o /dev/null -w '%{http_code}' -H 'Content-Type: application/json' -X POST -d "$2" "$BASE$1"; }

ADMIN_TOKEN="${ADMIN_TOKEN:-}"
if [ -z "$ADMIN_TOKEN" ] && [ -t 0 ]; then
  printf '관리 토큰 (모르면 Enter, 화면에 안 보임): '
  read -rs ADMIN_TOKEN
  echo
fi

say "== 점검 대상 $BASE · $(date '+%F %T')"

say "== A. 주소 · HTTPS · 상태"
if [ "$HTTPS" = 1 ]; then
  eq "A1 http → https 이동" "308 https://$HOST/" "$("${C[@]}" -o /dev/null -w '%{http_code} %{redirect_url}' "http://$HOST/")"
  eq "A2 www → 대표 주소 이동" "301 https://$HOST/" "$("${C[@]}" -o /dev/null -w '%{http_code} %{redirect_url}' "https://www.$HOST/")"
  END=$(echo | openssl s_client -connect "$HOST:443" -servername "$HOST" 2>/dev/null | openssl x509 -noout -enddate 2>/dev/null | cut -d= -f2)
  if [ -n "$END" ]; then info "A3 인증서 만료 $END (Caddy 가 만료 전에 자동 갱신)"; else bad "A3 인증서 읽기" "openssl 실패"; fi
fi
H=$("${C[@]}" "$BASE/health")
has "A4 /health UP" "$H" '"status":"UP"'
has "A4 /health db UP" "$H" '"db":"UP"'
info "A4 실행 중인 버전 $(printf '%s' "$H" | grep -o '"version":"[^"]*"')"

say "== B. 보안 헤더 · 비로그인 쿠키 (D-024 · D-025)"
HD=$(headers "$BASE/")
if [ "$HTTPS" = 1 ]; then
  has "B1 HSTS 1년" "$HD" 'strict-transport-security: max-age=31536000'
  has "B2 nosniff" "$HD" 'x-content-type-options: nosniff'
  has "B3 X-Frame-Options DENY" "$HD" 'x-frame-options: DENY'
  has "B4 frame-ancestors none" "$HD" "content-security-policy: frame-ancestors 'none'"
  has "B5 Referrer-Policy" "$HD" 'referrer-policy: strict-origin-when-cross-origin'
  if printf '%s' "$HD" | grep -qi '^server:'; then bad "B6 Server 헤더 숨김" "Server 헤더 있음"; else ok "B6 Server 헤더 숨김"; fi
fi
for P in / /privacy.html /api/v1/me /api/v1/categories /sitemap.xml; do
  if headers "$BASE$P" | grep -qi '^set-cookie:'; then bad "B7 비로그인 쿠키 없음 $P" "Set-Cookie 있음"; else ok "B7 비로그인 쿠키 없음 $P"; fi
done

say "== C. 화면 · 검색 유입 (D-030 · D-037 · D-038)"
HOME_HTML=$("${C[@]}" "$BASE/")
has "C1 홈 제목 '찾아가'" "$HOME_HTML" '<title>찾아가'
has "C1 홈 대표 주소" "$HOME_HTML" 'rel="canonical" href="https://chajaga.com/"'
has "C1 홈 미리보기 이미지" "$HOME_HTML" 'property="og:image" content="https://chajaga.com/og/default.png"'
has "C1 홈 처리방침 링크" "$HOME_HTML" 'href="/privacy.html"'
PRIV=$("${C[@]}" "$BASE/privacy.html")
has "C2 처리방침 버전 2" "$PRIV" '버전 2'
has "C2 이전 처리방침 링크" "$PRIV" '/privacy-2026-12-03.html'
has "C2 이전 처리방침 noindex" "$("${C[@]}" "$BASE/privacy-2026-12-03.html")" 'name="robots" content="noindex"'
ROB=$("${C[@]}" "$BASE/robots.txt")
has "C3 robots.txt 의 sitemap 위치" "$ROB" 'Sitemap: https://chajaga.com/sitemap.xml'
hasnt "C3 robots.txt 가 상세 페이지를 막지 않음" "$ROB" 'Disallow: /p/'
has "C4 sitemap 형식" "$(headers "$BASE/sitemap.xml")" 'content-type: application/xml'
SM=$("${C[@]}" "$BASE/sitemap.xml")
ge "C4 sitemap 주소 수" "$(printf '%s' "$SM" | grep -c '<loc>')" 2
PID=$(printf '%s' "$SM" | grep -o '/p/[0-9]*' | head -1 | cut -d/ -f3)
if [ -n "$PID" ]; then
  PG=$("${C[@]}" "$BASE/p/$PID")
  has "C5 sitemap 첫 상세 /p/$PID 미리보기 태그" "$PG" 'property="og:title"'
  hasnt "C5 sitemap 첫 상세 /p/$PID 에 noindex 없음" "$PG" 'name="robots"'
fi
eq "C6 없는 상세 페이지 404" 404 "$(code "$BASE/p/987654321")"
has "C6 404 안내 noindex" "$("${C[@]}" "$BASE/p/987654321")" 'content="noindex"'
eq "C6 숫자 아닌 상세 주소 404" 404 "$(code "$BASE/p/abc")"
eq "C7 미리보기 이미지 파일" "200 image/png" "$("${C[@]}" -o /dev/null -w '%{http_code} %{content_type}' "$BASE/og/default.png")"
eq "C7 즐겨찾기 스크립트" 200 "$(code "$BASE/js/favorites.js")"
has "C7 구독 확인 화면 noindex" "$("${C[@]}" "$BASE/subscribe-confirm.html")" 'content="noindex"'
has "C7 수신거부 화면 noindex" "$("${C[@]}" "$BASE/unsubscribe.html")" 'content="noindex"'

say "== D. 검색 API · 오류 코드"
ge "D1 시도 목록" "$("${C[@]}" "$BASE/api/v1/regions/sido" | grep -o '"code"' | wc -l | tr -d ' ')" 16
ge "D2 취업 상태 목록" "$("${C[@]}" "$BASE/api/v1/job-statuses" | grep -o '"code"' | wc -l | tr -d ' ')" 9
ge "D3 분야 탭 수" "$("${C[@]}" "$BASE/api/v1/categories" | grep -o '"chips"' | wc -l | tr -d ' ')" 5
eq "D4 정보 기준 시각" 200 "$(code "$BASE/api/v1/data-status")"
info "D4 $("${C[@]}" "$BASE/api/v1/data-status")"
M=$("${C[@]}" -H 'Content-Type: application/json' -X POST -d '{"age":25,"sido":"11"}' "$BASE/api/v1/policies/match")
ge "D5 25세 · 서울 검색 건수" "$(printf '%s' "$M" | grep -o '"count":[0-9]*' | head -1 | cut -d: -f2)" 1
MID=$(printf '%s' "$M" | grep -o '"id":[0-9]*' | head -1 | cut -d: -f2)
if [ "$HTTPS" = 1 ]; then
  has "D5 검색 응답 gzip 압축" "$("${C[@]}" -D - -o /dev/null -H 'Accept-Encoding: gzip' -H 'Content-Type: application/json' -X POST -d '{"age":25,"sido":"11"}' "$BASE/api/v1/policies/match")" 'content-encoding: gzip'
fi
eq "D6 나이 없이 검색 400" 400 "$(post_json /api/v1/policies/match '{"sido":"11"}')"
eq "D6 없는 시도 400" 400 "$(post_json /api/v1/policies/match '{"age":25,"sido":"46"}')"
eq "D6 소득에 글자 400" 400 "$(post_json /api/v1/policies/match '{"age":25,"sido":"11","income":"NULL"}')"
has "D6 오류 응답에 사유(message)" "$("${C[@]}" -H 'Content-Type: application/json' -X POST -d '{"sido":"11"}' "$BASE/api/v1/policies/match")" '"message"'
if [ -n "$MID" ]; then
  eq "D7 상세 조회 200 (/api/v1/policies/$MID)" 200 "$(code "$BASE/api/v1/policies/$MID")"
  eq "D9 잘못된 이동 종류 400" 400 "$(code "$BASE/go/$MID?to=bad")"
  # 신청처 이동: 검색 결과 앞쪽 정책 중 신청 · 참고 링크가 있는 것 하나가 원본 사이트(http/https)로 302. curl 이라 지표에 안 들어간다
  GO=""
  for G in $(printf '%s' "$M" | grep -o '"id":[0-9]*' | head -5 | cut -d: -f2); do
    for Q in "" "?to=ref"; do
      R=$("${C[@]}" -o /dev/null -w '%{http_code} %{redirect_url}' "$BASE/go/$G$Q")
      case "$R" in "302 http"*) GO="/go/$G$Q → ${R#302 }"; break 2 ;; esac
    done
  done
  if [ -n "$GO" ]; then ok "D9 신청처 이동 302 ($GO)"; else bad "D9 신청처 이동" "앞쪽 정책 5개에서 302 없음"; fi
else
  bad "D7 상세 조회" "검색 결과에서 정책 번호를 못 찾음"
fi
eq "D7 없는 정책 404" 404 "$(code "$BASE/api/v1/policies/0")"
eq "D7 숫자 아닌 정책 번호 400" 400 "$(code "$BASE/api/v1/policies/abc")"
eq "D8 옛 전체 목록 API 없음" 404 "$(code "$BASE/api/v1/policies")"
eq "D9 없는 정책 신청처 이동 404" 404 "$(code "$BASE/go/987654321")"
eq "D10 없는 정책 캘린더 파일 404" 404 "$(code "$BASE/p/987654321/deadline.ics")"
eq "D11 화면에 없는 탭 코드 400" 400 "$(code -X POST "$BASE/api/v1/usage/tab?code=nope")"

say "== E. 로그인 · 탈퇴 · 알림 구독 (D-031 · D-032)"
ME=$("${C[@]}" "$BASE/api/v1/me")
has "E1 로그인 상태 API (비로그인)" "$ME" '"loggedIn":false'
if printf '%s' "$ME" | grep -qF '"loginAvailable":true'; then
  info "E1 카카오 로그인 켜짐"
  LH=$(headers "$BASE/oauth2/authorization/kakao")
  has "E2 로그인 시작 → 카카오" "$LH" 'location: https://kauth.kakao.com/oauth/authorize'
  # 스프링은 주소의 : / 를 인코딩하지 않고 보낼 수도 있다(쿼리에서 허용되는 글자). 풀어서 비교한다
  LHD=$(printf '%s' "$LH" | sed -e 's/%3A/:/g' -e 's/%3a/:/g' -e 's/%2F/\//g' -e 's/%2f/\//g')
  has "E2 돌아올 주소 = 운영(https)" "$LHD" 'redirect_uri=https://chajaga.com/login/oauth2/code/kakao'
  hasnt "E2 동의항목 요청 없음" "$LH" 'scope='
  has "E2 세션 쿠키 HttpOnly" "$LH" 'HttpOnly'
  has "E2 세션 쿠키 Secure" "$LH" 'Secure'
  has "E2 세션 쿠키 SameSite=Lax" "$LH" 'SameSite=Lax'
else
  info "E1 카카오 로그인 꺼짐 (운영 설정에 카카오 키 없음) — 로그인 · 탈퇴 수동 항목은 켠 뒤에 한다"
fi
eq "E3 비로그인 즐겨찾기 서버 목록 401" 401 "$(code "$BASE/api/v1/me/favorites")"
eq "E3 비로그인 탈퇴 요청 403 (CSRF)" 403 "$(code -X DELETE "$BASE/api/v1/me")"
eq "E3 CSRF 없는 로그아웃 403" 403 "$(code -X POST "$BASE/logout")"
info "E4 알림 구독 $("${C[@]}" "$BASE/api/v1/subscriptions/available")"
eq "E5 모양 틀린 수신거부 토큰 400" 400 "$(code -X POST "$BASE/api/v1/subscriptions/unsubscribe?t=short")"
eq "E5 모양 틀린 구독 확인 토큰 400" 400 "$(post_json /api/v1/subscriptions/confirm '{"token":"short"}')"

say "== F. 관리 경로 (D-036)"
eq "F1 관리자 화면 비로그인 401" 401 "$(code "$BASE/admin.html")"
eq "F1 관리 API 토큰 없음 401" 401 "$(code "$BASE/api/v1/admin/sources")"
eq "F1 관리 API 틀린 토큰 401" 401 "$(code -H 'X-Admin-Token: wrong-token' "$BASE/api/v1/admin/sources")"
eq "F1 헤더 없는 관리 POST 403 (CSRF, 실행 안 됨)" 403 "$(code -X POST "$BASE/api/v1/admin/alert-test")"
if [ -n "$ADMIN_TOKEN" ]; then
  A=(-H "X-Admin-Token: $ADMIN_TOKEN")
  SRC=$("${C[@]}" "${A[@]}" "$BASE/api/v1/admin/sources")
  TODAY=$(date +%F)
  YDAY=$(date -v-1d +%F 2>/dev/null || date -d yesterday +%F)
  info "F2 $(printf '%s' "$SRC" | grep -o '"running":[^,]*')"
  for S in youth kstartup myhome alio cleaneye; do
    ROW=$(printf '%s' "$SRC" | grep -o "\"code\":\"$S\"[^}]*\"status\":\"[A-Z]*\"")
    SHOWN=$(printf '%s' "$ROW" | grep -o '"shownPolicies":[0-9]*' | cut -d: -f2)
    LAST=$(printf '%s' "$ROW" | grep -o '"lastSuccessAt":"[^"]*"' | cut -d'"' -f4)
    STATUS=$(printf '%s' "$ROW" | grep -o '"status":"[A-Z]*"' | cut -d'"' -f4)
    # 최근 실행이 성공이고, 마지막 성공이 오늘(04:32 전에 돌리면 어제)이어야 한다
    case "$STATUS:$LAST" in
      SUCCESS:"$TODAY"*|SUCCESS:"$YDAY"*) ok "F2 $S 매일 갱신 — 보임 ${SHOWN:-?} · 마지막 성공 $LAST" ;;
      *) bad "F2 $S 매일 갱신" "최근 실행 ${STATUS:-없음} · 마지막 성공 ${LAST:-없음}" ;;
    esac
  done
  eq "F2 구독 상태 API" 200 "$(code "${A[@]}" "$BASE/api/v1/admin/subscriptions")"
  info "F2 구독 $("${C[@]}" "${A[@]}" "$BASE/api/v1/admin/subscriptions")"
  info "F2 결과 캐시 $("${C[@]}" "${A[@]}" "$BASE/api/v1/admin/match-cache")"
  eq "F2 사용 지표 API" 200 "$(code "${A[@]}" "$BASE/api/v1/admin/usage?days=1")"
  if [ "${ALERT:-0}" = 1 ]; then
    eq "F3 디스코드 시험 알림 보냄 (도착은 디스코드에서 확인)" 200 "$(code -X POST "${A[@]}" "$BASE/api/v1/admin/alert-test")"
  fi
else
  info "F2 관리 토큰 없이 실행 — 출처별 매일 갱신 확인은 건너뜀 (서버 점검 S5 에서도 본다)"
fi

if [ "${RATE:-0}" = 1 ] && [ -n "$MID" ]; then
  say "== G. 요청 제한 (상세 조회 1분 30번, D-027)"
  FIRST=""
  for i in $(seq 1 35); do
    if [ "$(code "$BASE/api/v1/policies/$MID")" = 429 ]; then FIRST=$i; break; fi
  done
  if [ -n "$FIRST" ]; then
    ok "G1 상세 조회 제한 — 이번 반복 ${FIRST}번째에 429 (앞의 상세 · /p/ 요청과 같은 카운터)"
  else
    bad "G1 상세 조회 제한" "35번 안에 429 없음"
  fi
fi

say "== 합계: PASS $PASS · FAIL $FAIL · 결과 파일 $OUT"
[ "$FAIL" -eq 0 ]
