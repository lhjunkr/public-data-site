package kr.hojun.policymatch.mail;

/**
 * 이메일 발송. 구현체는 Resend HTTP API(ResendEmailSender) 하나이고, 테스트는 가짜(FakeEmailSender)를 쓴다.
 *
 * 운영 알림(AlertSender)과 달리 실패를 숨기지 않는다. 확인 메일이 가지 않았는데 "보냈습니다"라고 답하면
 * 사용자는 오지 않는 메일을 기다리게 된다. 그래서 실패하면 EmailSendException 을 던지고, 호출한 쪽이 처리한다.
 *
 * 배경: docs/decisions.md D-032
 */
public interface EmailSender {

    /** 발송 설정(API 키)이 있는지. false 면 구독 기능 전체가 꺼진다(화면은 버튼을 숨긴다). */
    boolean enabled();

    /** 메일을 보낸다. 실패하면 EmailSendException, 꺼져 있을 때 부르면 IllegalStateException. */
    void send(OutgoingEmail email);
}
