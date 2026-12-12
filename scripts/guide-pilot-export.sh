#!/usr/bin/env bash
# 12/12 Gemini 파일럿 입력 내보내기 (D-039). 운영 DB 에서 읽기만 한다.
#   1) 추가 10건 원문 스냅숏            → docs/guide-pilot/raw-extra-2026-12-12.jsonl  (10줄이면 정상)
#   2) 출처별 모집단(정책 수 · 원문 글자) → docs/guide-pilot/population-2026-12-12.tsv  (머리 1줄 + 출처 5줄)
#   다음: ./gradlew guidePilot -Psmoke → ./gradlew guidePilot
# 사용 (맥, 휴대폰 핫스팟 — 서버 SSH):  bash scripts/guide-pilot-export.sh   (10초 안쪽)
set -uo pipefail
cd "$(dirname "$0")/.."

DB=(-i "$HOME/.ssh/oracle-db.key" ubuntu@168.110.46.199)
# -N: 칼럼 이름 줄 없음(JSON 줄만) · -r: 줄바꿈 · 역슬래시를 바꾸지 않음
NO_HEADER="docker exec -i policy-mysql sh -c 'exec mysql --default-character-set=utf8mb4 -B -N -r \"\$MYSQL_DATABASE\"'"
WITH_HEADER="docker exec -i policy-mysql sh -c 'exec mysql --default-character-set=utf8mb4 -B \"\$MYSQL_DATABASE\"'"

mkdir -p docs/guide-pilot
ssh "${DB[@]}" "$NO_HEADER" < scripts/guide-pilot-export.sql > docs/guide-pilot/raw-extra-2026-12-12.jsonl
ssh "${DB[@]}" "$WITH_HEADER" < scripts/guide-pilot-population.sql > docs/guide-pilot/population-2026-12-12.tsv

echo "추가 원문 줄 수(10이면 정상): $(wc -l < docs/guide-pilot/raw-extra-2026-12-12.jsonl | tr -d ' ')"
echo "모집단:"
cat docs/guide-pilot/population-2026-12-12.tsv
