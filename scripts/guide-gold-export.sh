#!/usr/bin/env bash
# 12/11 정답 세트 원문 내보내기 (D-039). 운영 DB에서 읽기만 한다.
#   대상: 정답 세트 20개(docs/guide-pipeline.md §6) + 작성 예시 1개(5210)
#   결과: build/guide-gold-raw.jsonl (한 줄에 정책 1개, JSON) — 21줄이면 정상
#   다음: python3 scripts/guide-gold-template.py → docs/guide-gold/{id}.md (원문 + 빈 정답 칸)
# 사용 (맥, 휴대폰 핫스팟 — 서버 SSH):  bash scripts/guide-gold-export.sh   (10초 안쪽)
set -uo pipefail
cd "$(dirname "$0")/.."

OUT=build/guide-gold-raw.jsonl
DB=(-i "$HOME/.ssh/oracle-db.key" ubuntu@168.110.46.199)
mkdir -p build
ssh "${DB[@]}" "docker exec -i policy-mysql sh -c 'exec mysql --default-character-set=utf8mb4 -B -N -r \"\$MYSQL_DATABASE\"'" \
    < scripts/guide-gold-export.sql > "$OUT"
echo "줄 수(21이면 정상): $(wc -l < "$OUT" | tr -d ' ')"
echo "끝 — $OUT"
