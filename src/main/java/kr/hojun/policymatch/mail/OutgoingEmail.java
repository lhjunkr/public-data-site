package kr.hojun.policymatch.mail;

import java.util.Map;

/**
 * 보낼 메일 한 통 (D-032). 받는 사람은 한 명뿐이다 — 여러 명을 한 통에 넣으면 서로의 주소가 보인다.
 *
 * @param to             받는 주소 1개
 * @param subject        제목
 * @param text           글자만 보이는 메일 앱용 본문
 * @param html           HTML 본문. 넣는 값은 미리 이스케이프해야 한다
 * @param headers        메일 머리글 (12/27: 수신거부 List-Unsubscribe · List-Unsubscribe-Post). 없으면 빈 Map
 * @param idempotencyKey 같은 메일을 두 번 보내지 않게 하는 열쇠 (12/27 주간 요약). 없으면 null.
 *                       Resend 는 같은 열쇠의 요청을 24시간 동안 한 번만 보낸다
 */
public record OutgoingEmail(String to, String subject, String text, String html,
                            Map<String, String> headers, String idempotencyKey) {

    public OutgoingEmail {
        headers = headers == null ? Map.of() : Map.copyOf(headers);
    }

    /** 머리글 · 열쇠 없는 메일 (12/26 확인 메일) */
    public OutgoingEmail(String to, String subject, String text, String html) {
        this(to, subject, text, html, Map.of(), null);
    }
}
