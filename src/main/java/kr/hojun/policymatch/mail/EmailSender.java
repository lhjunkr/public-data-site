package kr.hojun.policymatch.mail;

/**
 * 이메일 발송 (D-032). 구현은 Resend HTTP API(ResendEmailSender) 하나이고, 테스트는 가짜(FakeEmailSender)를 쓴다.
 *
 * 알림(AlertSender)과 달리 실패를 숨기지 않는다: 확인 메일이 가지 않았는데 "보냈습니다"라고 답하면
 * 사용자는 오지 않는 메일을 기다린다. 그래서 실패하면 EmailSendException 을 던지고, 부른 쪽이 처리한다.
 */
public interface EmailSender {

    /** 발송 설정(키)이 있는가. false 면 구독 기능 전체가 꺼진다(화면은 버튼을 숨김) */
    boolean enabled();

    /** 보낸다. 실패하면 EmailSendException. 꺼져 있을 때 부르면 IllegalStateException */
    void send(OutgoingEmail email);
}
