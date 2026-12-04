package kr.hojun.policymatch.subscribe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import kr.hojun.policymatch.mail.OutgoingEmail;
import kr.hojun.policymatch.match.MatchRequest;
import kr.hojun.policymatch.region.SidoNames;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** 확인 메일 내용. 시도 이름은 설정(application.yml)의 이름을 쓴다. (D-032) */
@SpringBootTest
class ConfirmEmailTest {

    @Autowired SidoNames sidoNames;

    @Test
    void 링크는_확인_페이지의_샵_뒤에_토큰을_붙이고_선택_항목은_값을_쓰지_않는다() {
        ConfirmEmail confirmEmail = new ConfirmEmail("https://chajaga.com/", sidoNames);
        String token = SubscribeTokens.newToken();

        OutgoingEmail mail = confirmEmail.build("me@example.com",
                token, new MatchRequest(25, "11", 3500L, "0013003"));

        String link = "https://chajaga.com/subscribe-confirm.html#t=" + token;
        assertTrue(mail.text().contains(link), mail.text());
        assertTrue(mail.html().contains("href=\"" + link + "\""), mail.html());
        assertTrue(mail.text().contains("25세 · 서울"), mail.text());
        assertTrue(mail.text().contains("연소득 입력함 · 취업 상태 선택함"), mail.text());
        assertFalse(mail.text().contains("3500") || mail.html().contains("3500"));
        assertFalse(mail.text().contains("미취업") || mail.html().contains("미취업"));
        assertEquals("me@example.com", mail.to());
    }

    @Test
    void 선택_항목이_없으면_입력_안_함으로_쓴다() {
        ConfirmEmail confirmEmail = new ConfirmEmail("http://localhost:8080", sidoNames);

        String text = confirmEmail.build("me@example.com", SubscribeTokens.newToken(),
                new MatchRequest(30, "11", null, null)).text();

        assertTrue(text.contains("http://localhost:8080/subscribe-confirm.html#t="), text);
        assertTrue(text.contains("30세 · 서울 · 연소득 입력 안 함 · 취업 상태 선택 안 함"), text);
    }
}
