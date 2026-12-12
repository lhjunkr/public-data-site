# Gemini 파일럿 (12/12) — 추출 결과 · 토큰 · 비용

D-039(모든 정책에 AI 가이드)의 12/14 전체 배치 전 시험. 정답 20개 + 출처별 무작위 10개를 실제 Gemini 로 추출해
토큰 · 비용 · 실패율을 재고 전체 1회 비용을 추정했다. 결과 정리: [`../guide-pipeline.md`](../guide-pipeline.md) §9

| 파일 | 내용 |
|---|---|
| `raw-extra-2026-12-12.jsonl` | 추가 10건 원문 스냅숏(운영 DB, 씨앗 1212) — `scripts/guide-pilot-export.sh` |
| `population-2026-12-12.tsv` | 출처별 정책 수 · 보내는 칸의 원문 글자 평균 · 최대(전체 비용 추정용) |
| `gemini-3.1-flash-lite.json` · `gemini-3.5-flash-lite.json` | 추출 결과 30건(정답 세트와 같은 키) — **12/13 채점 입력** |
| `calls.tsv` | 호출 1건마다 토큰 · 시간 · 상태 · 시도 횟수 · 근거 일치(예비) |
| `summary.txt` | 실행기 출력 그대로(모델별 요약 · 전체 1회 추정) |

- 입력: 정답 20개는 `../guide-gold/raw-2026-12-11.jsonl`(예시 5210 제외) — 정답과 같은 원문이라 12/13 채점이 공정하다.
- 실행: `bash scripts/guide-pilot-export.sh`(핫스팟) → `./gradlew guidePilot -Psmoke`(1건) → `./gradlew guidePilot`
- 코드: 실행기 `src/test/java/kr/hojun/policymatch/guide/GuidePilot.java`, 호출 · 입력 · 프롬프트는 운영 코드(`guide` 패키지)를 그대로 쓴다.
- 프롬프트 판: `2026-12-12.1`(`src/main/resources/guide/`). 판을 바꿔 다시 돌리면 이 폴더의 결과 파일을 덮어쓴다 → 비교하려면 커밋 이력으로.
