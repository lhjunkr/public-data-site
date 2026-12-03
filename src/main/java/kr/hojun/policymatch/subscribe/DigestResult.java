package kr.hojun.policymatch.subscribe;

/**
 * 주간 요약 한 번 실행한 결과 (D-032 "12/27 추가"). 관리용 API 가 그대로 돌려주고, 로그에 한 줄로 남긴다.
 *
 * @param due     이번에 차례가 된 구독 수 (한 번에 최대 subscribe.digest-max-per-run)
 * @param sent    메일을 보낸 수
 * @param empty   새 정책 · 마감 임박이 모두 0건이라 보내지 않고 처리만 한 수
 * @param failed  실패 수 — 처리 표시를 하지 않아 다음 실행(내일) 때 다시 차례가 된다
 * @param note    꺼짐 · 이미 실행 중 같은 안내. 정상이면 빈 글
 */
public record DigestResult(int due, int sent, int empty, int failed, String note) {

    static DigestResult skipped(String note) {
        return new DigestResult(0, 0, 0, 0, note);
    }
}
