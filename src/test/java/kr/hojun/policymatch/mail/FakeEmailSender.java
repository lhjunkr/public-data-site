package kr.hojun.policymatch.mail;

import java.util.ArrayList;
import java.util.List;

/** 테스트용 가짜 발송기 (D-032). 진짜로 보내지 않고 보내려던 메일만 기억한다. fail = true 면 Resend 한도 초과처럼 실패한다 */
public class FakeEmailSender implements EmailSender {

    public final List<OutgoingEmail> sent = new ArrayList<>();
    public boolean fail = false;

    @Override
    public boolean enabled() {
        return true;
    }

    @Override
    public void send(OutgoingEmail email) {
        if (fail) {
            throw new EmailSendException(429, "HTTP 429 daily_quota_exceeded");
        }
        sent.add(email);
    }
}
