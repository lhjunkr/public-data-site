package kr.hojun.policymatch.subscribe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import kr.hojun.policymatch.mail.OutgoingEmail;
import kr.hojun.policymatch.match.IncomeStatus;
import kr.hojun.policymatch.match.MatchedPolicy;
import kr.hojun.policymatch.region.SidoNames;
import kr.hojun.policymatch.subscribe.SubscriptionStore.DueSubscription;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** 주간 요약 메일 내용 (D-032 "12/27 추가"). 시도 이름은 설정(application.yml)의 이름을 쓴다 */
@SpringBootTest
class DigestEmailTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 27);
    static final String TOKEN = "unsubTokenForDigestEmail_0123456789abcdefAB";

    @Autowired SidoNames sidoNames;

    private DigestEmail digestEmail() {
        return new DigestEmail("https://chajaga.com/", new ConfirmEmail("https://chajaga.com", sidoNames));
    }

    private static DueSubscription sub(Long income) {
        return new DueSubscription(7, "me@example.com", 25, "11", income, "0013003", TOKEN,
                LocalDateTime.of(2026, 12, 20, 8, 5, 0));
    }

    private static MatchedPolicy policy(long id, String title, LocalDate end) {
        return new MatchedPolicy(id, title, null, null, null, null, null, IncomeStatus.MET, null, false,
                List.of(), "kstartup", null, end, false, false);
    }

    @Test
    void 제목에_건수_본문에_상세_링크_머리글에_1클릭_수신거부() {
        OutgoingEmail mail = digestEmail().build(sub(3500L),
                List.of(policy(101, "청년 월세 지원", LocalDate.of(2027, 1, 31))),
                List.of(policy(102, "청년 인턴", TODAY.plusDays(3))), TODAY);

        assertEquals("[찾아가] 25세 · 서울 — 새 정책 1건 · 마감 임박 1건", mail.subject());
        assertTrue(mail.text().contains("https://chajaga.com/p/101"), mail.text());
        assertTrue(mail.text().contains("[K-Startup]"), mail.text());
        assertTrue(mail.text().contains("마감 12/30 (D-3)"), mail.text());
        assertTrue(mail.html().contains("href=\"https://chajaga.com/p/102\""), mail.html());
        assertTrue(mail.text().contains("https://chajaga.com/unsubscribe.html#t=" + TOKEN), mail.text());
        assertTrue(mail.html().contains("https://chajaga.com/unsubscribe.html#t=" + TOKEN), mail.html());
        assertEquals("<https://chajaga.com/api/v1/subscriptions/unsubscribe?t=" + TOKEN + ">", mail.headers().get("List-Unsubscribe"));
        assertEquals("List-Unsubscribe=One-Click", mail.headers().get("List-Unsubscribe-Post"));
        assertEquals("digest-7-2026-12-20T08:05", mail.idempotencyKey());
    }

    @Test
    void 소득_취업_상태_값은_본문에도_링크에도_넣지_않는다() {
        OutgoingEmail mail = digestEmail().build(sub(3500L), List.of(policy(1, "정책", null)), List.of(), TODAY);

        assertFalse(mail.text().contains("3500") || mail.html().contains("3500"));
        assertFalse(mail.text().contains("income") || mail.html().contains("income"));
        assertFalse(mail.text().contains("0013003") || mail.html().contains("0013003"));
        assertTrue(mail.text().contains("https://chajaga.com/#age=25&sido=11"), "전체 결과 링크는 나이 · 시도만");
    }

    @Test
    void 정책_제목은_HTML에서_이스케이프한다() {
        OutgoingEmail mail = digestEmail().build(sub(null),
                List.of(policy(1, "<script>alert(1)</script> 지원", null)), List.of(), TODAY);

        assertFalse(mail.html().contains("<script>"), mail.html());
        assertTrue(mail.html().contains("&lt;script&gt;"), mail.html());
        assertEquals("[찾아가] 25세 · 서울 — 새 정책 1건", mail.subject());
    }

    @Test
    void 묶음마다_10건까지만_적고_나머지는_외_n건() {
        List<MatchedPolicy> many = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            many.add(policy(i, "정책 " + i, null));
        }

        OutgoingEmail mail = digestEmail().build(sub(null), many, List.of(), TODAY);

        assertTrue(mail.text().contains("- 정책 10 ["), mail.text());
        assertFalse(mail.text().contains("- 정책 11 ["), mail.text());
        assertTrue(mail.text().contains("외 2건"), mail.text());
        assertTrue(mail.subject().contains("새 정책 12건"), mail.subject());
    }
}
