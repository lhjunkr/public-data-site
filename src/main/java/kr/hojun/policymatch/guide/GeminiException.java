package kr.hojun.policymatch.guide;

/**
 * Gemini 호출 실패. 메시지에는 HTTP 상태와 Gemini 오류 종류 · 메시지 앞부분만 담는다. API 키는 넣지 않는다.
 */
public class GeminiException extends RuntimeException {

    private final int status;

    public GeminiException(int status, String reason) {
        super(reason);
        this.status = status;
    }

    /** HTTP 상태 코드. 연결 실패 · 시간 초과처럼 응답이 없으면 0. */
    public int status() {
        return status;
    }

    /** 잠시 뒤 다시 하면 될 수 있는 실패: 요청 한도(429) · 서버 오류(5xx) · 연결 실패(0). 400 · 403 은 다시 해도 같다. */
    public boolean retryable() {
        return status == 0 || status == 429 || status >= 500;
    }
}
