#!/usr/bin/env bash
# 신청 완주 가이드 12/10 측정 (D-039 · D-041). 운영 DB에서 읽기만 한다.
#   1. 출처별 원문 칸 채움률   2. 민감 후보 수(규칙 4)와 키워드로만 걸린 제목   3. 정답 세트 후보(출처 · 탭별 수요 상위)
#   5. 만 18세 미만 구독 수(규칙 1)   6 · 7. 신청 · 참고 링크 유무와 도메인   8. 민감 키워드별 건수
#   9. 나이 하한 분포(규칙 1 기준 나이)
#   서류 칸 원문은 build/guide-docs-raw.tsv 로 따로 내보낸다(12/11 서류 사전 초안용)
# 사용 (맥, 휴대폰 핫스팟 — 서버 SSH):  bash scripts/guide-measure-server.sh   (1분 안쪽)
#   결과는 화면과 build/guide-measure-server.txt 에 남는다.
set -uo pipefail
cd "$(dirname "$0")/.."

OUT=build/guide-measure-server.txt
DB=(-i "$HOME/.ssh/oracle-db.key" ubuntu@168.110.46.199)
mkdir -p build
: > "$OUT"
run() {
    echo "== $1" | tee -a "$OUT"
    ssh "${DB[@]}" "docker exec -i policy-mysql sh -c 'exec mysql --default-character-set=utf8mb4 -t \"\$MYSQL_DATABASE\"'" < "$2" 2>&1 | tee -a "$OUT"
}

run "1 · 2 · 3 · 5 ~ 9. 채움률 · 민감 후보 · 18세 미만 구독 · 링크 · 나이 ($(TZ=Asia/Seoul date '+%Y-%m-%d %H:%M'))" scripts/guide-fill-rate.sql
run "4. 정답 세트 후보" scripts/guide-gold-candidates.sql
echo "== 9. 서류 칸 원문 → build/guide-docs-raw.tsv" | tee -a "$OUT"
ssh "${DB[@]}" "docker exec -i policy-mysql sh -c 'exec mysql --default-character-set=utf8mb4 -B \"\$MYSQL_DATABASE\"'" \
    < scripts/guide-docs-export.sql > build/guide-docs-raw.tsv 2>> "$OUT"
wc -l build/guide-docs-raw.tsv | tee -a "$OUT"
echo "끝 — $OUT"
