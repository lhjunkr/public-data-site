package kr.hojun.policymatch.alert;

/**
 * 운영 알림 발송. 사람이 바로 봐야 하는 일만 보낸다(매일 갱신 실패, 새 의견 등).
 * 구현체는 실패해도 예외를 던지면 안 된다. 알림 때문에 본 작업이 실패해서는 안 되기 때문이다.
 *
 * 배경: docs/decisions.md D-026
 */
public interface AlertSender {

    void send(String text);
}
