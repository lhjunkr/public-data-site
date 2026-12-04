package kr.hojun.policymatch.mail;

/**
 * 메일 발송 실패. 메시지에는 HTTP 상태와 Resend 오류 종류만 담는다.
 * 받는 주소 · 본문(확인 링크) · API 키는 넣지 않는다. 이 메시지는 로그와 디스코드 알림으로 나가기 때문이다.
 */
public class EmailSendException extends RuntimeException {

    private final int status;

    public EmailSendException(int status, String reason) {
        super(reason);
        this.status = status;
    }

    /** HTTP 상태 코드. 연결 실패 · 시간 초과처럼 응답이 없으면 0. */
    public int status() {
        return status;
    }
}
