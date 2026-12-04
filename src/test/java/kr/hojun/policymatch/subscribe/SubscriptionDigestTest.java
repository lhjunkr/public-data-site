package kr.hojun.policymatch.subscribe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import kr.hojun.policymatch.mail.FakeEmailConfig;
import kr.hojun.policymatch.mail.FakeEmailSender;
import kr.hojun.policymatch.mail.OutgoingEmail;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * 알림 구독의 주간 요약 · 수신거부 · 미확인 신청 파기. 기준: 테스트 메일 수신, 수신거부 1클릭.
 *
 *  - 실제 Resend 대신 가짜 발송기(FakeEmailConfig)를 쓴다. 예약은 꺼져 있고(build.gradle) run() · purge() 를 직접 부른다.
 *  - 로컬 DB 에 실제 구독 행이 있을 수 있어, 테스트마다 subscription 을 비우고 시작한다(트랜잭션이라 끝나면 롤백).
 *  - 정책은 시험용 시도 '97' 에만 둔다. 실제 데이터가 결과에 섞이지 않는다.
 *
 * 배경: docs/decisions.md D-032
 */
@SpringBootTest(properties = "admin.token=test-token")
@Import(FakeEmailConfig.class)
@Transactional
class SubscriptionDigestTest {

    static final String TOKEN = "unsubTokenForDigestTest_0123456789abcdefABC";   // 43자(unsubscribe_token 은 CHAR(43))

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeEmailSender mail;
    @Autowired SubscriptionDigestJob digestJob;
    @Autowired SubscriptionRetentionJob retentionJob;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mail.sent.clear();
        mail.fail = false;
        jdbc.update("DELETE FROM subscription");
        jdbc.update("INSERT INTO region (code, sido, name) VALUES ('97001', '97', '시험구')");
        insertPolicy("T-DG-NEW", "T-DG 새 정책", "'2099-12-31'", 0);
        // 마감일은 자바의 한국 날짜로 정한다. CI 의 MySQL 은 UTC 라 CURDATE() 가 한국 날짜와 하루 다를 수 있다(새벽 0 ~ 9시)
        insertPolicy("T-DG-CLOSE", "T-DG 마감 임박", "'" + LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(3) + "'", 30);
        insertPolicy("T-DG-OLD", "T-DG 오래된 정책", "'2099-12-31'", 30);
        jdbc.update("""
                INSERT INTO subscription (email, status, age, sido, confirm_sent_at, confirmed_at, unsubscribe_token)
                VALUES ('t-dg@example.com', 'ACTIVE', 25, '97', NOW(), NOW(), ?)
                """, TOKEN);
    }

    /** 25세 · 시도 97 에 나오는 정책을 넣는다. createdDaysAgo 일 전에 처음 들어온 것으로 만든다. */
    private void insertPolicy(String no, String title, String endDateSql, int createdDaysAgo) {
        jdbc.update("""
                INSERT INTO policy (policy_no, title, age_limit_yn, min_age, max_age, earn_cnd_se_cd, view_count,
                                    apply_start_date, apply_end_date, created_at)
                VALUES (?, ?, 'N', 19, 39, '0043001', 0, '2026-01-01', %s, NOW() - INTERVAL %d DAY)
                """.formatted(endDateSql, createdDaysAgo), no, title);
        jdbc.update("INSERT INTO policy_sido (policy_id, sido) SELECT id, '97' FROM policy WHERE policy_no = ?", no);
        jdbc.update("INSERT INTO policy_category (policy_id, category_code) SELECT id, 'housing.rent' FROM policy WHERE policy_no = ?", no);
    }

    private static RequestPostProcessor from(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private Object lastDigestAt() {
        return jdbc.queryForMap("SELECT last_digest_at FROM subscription WHERE email = 't-dg@example.com'").get("last_digest_at");
    }

    @Test
    void 차례가_된_구독에게_새_정책과_마감_임박을_보내고_7일_안에는_다시_보내지_않는다() {
        DigestResult first = digestJob.run(false);

        assertEquals(1, first.due());
        assertEquals(1, first.sent());
        assertEquals(1, mail.sent.size());
        OutgoingEmail sent = mail.sent.get(0);
        assertEquals("t-dg@example.com", sent.to());
        assertEquals("[찾아가] 25세 · 97 — 새 정책 1건 · 마감 임박 1건", sent.subject());
        assertTrue(sent.text().contains("T-DG 새 정책"), sent.text());
        assertTrue(sent.text().contains("T-DG 마감 임박"), sent.text());
        assertTrue(sent.text().contains("(D-3)"), sent.text());
        assertFalse(sent.text().contains("T-DG 오래된 정책"), "새 것도 마감 임박도 아닌 정책은 넣지 않는다");
        // 수신거부 두 갈래: 본문 링크(페이지) · 메일 앱 버튼용 머리글(RFC 8058)
        assertTrue(sent.text().contains("/unsubscribe.html#t=" + TOKEN), sent.text());
        assertEquals("<https://chajaga.com/api/v1/subscriptions/unsubscribe?t=" + TOKEN + ">", sent.headers().get("List-Unsubscribe"));
        assertEquals("List-Unsubscribe=One-Click", sent.headers().get("List-Unsubscribe-Post"));
        assertNotNull(sent.idempotencyKey());
        assertNotNull(lastDigestAt(), "보낸 뒤 처리 시각을 남긴다");

        DigestResult again = digestJob.run(false);

        assertEquals(0, again.due(), "7일이 지나기 전에는 차례가 아니다");
        assertEquals(1, mail.sent.size());
    }

    @Test
    void 일주일_뒤에는_지난_처리_이후_들어온_정책만_새_정책이다() {
        jdbc.update("UPDATE subscription SET last_digest_at = NOW() - INTERVAL 8 DAY WHERE email = 't-dg@example.com'");
        jdbc.update("UPDATE policy SET created_at = NOW() - INTERVAL 10 DAY WHERE policy_no = 'T-DG-NEW'");

        DigestResult result = digestJob.run(false);

        assertEquals(1, result.sent());
        OutgoingEmail sent = mail.sent.get(0);
        assertEquals("[찾아가] 25세 · 97 — 마감 임박 1건", sent.subject());
        assertFalse(sent.text().contains("T-DG 새 정책"), "지난 메일 전에 들어온 정책은 새 정책이 아니다");
    }

    @Test
    void 새_정책도_마감_임박도_없으면_보내지_않고_처리만_한다() {
        jdbc.update("UPDATE policy SET active = FALSE WHERE policy_no IN ('T-DG-NEW', 'T-DG-CLOSE')");

        DigestResult result = digestJob.run(false);

        assertEquals(0, result.sent());
        assertEquals(1, result.empty());
        assertEquals(0, mail.sent.size());
        assertNotNull(lastDigestAt(), "빈 주도 처리한 것으로 표시 — 다음 차례는 7일 뒤");
    }

    @Test
    void 보내지_못하면_처리_표시를_하지_않아_다음_실행에_다시_차례가_된다() {
        mail.fail = true;

        DigestResult failed = digestJob.run(false);

        assertEquals(1, failed.failed());
        assertNull(lastDigestAt());

        mail.fail = false;
        DigestResult retried = digestJob.run(false);

        assertEquals(1, retried.sent());
        assertEquals(1, mail.sent.size());
    }

    @Test
    void 강제_실행은_7일_조건_없이_보낸다() {
        digestJob.run(false);
        assertEquals(1, mail.sent.size());

        DigestResult forced = digestJob.run(true);

        assertEquals(1, forced.due());
        assertEquals(2, mail.sent.size());
    }

    @Test
    void 수신거부는_1클릭으로_그_주소의_줄을_모두_지우고_다시_눌러도_200() throws Exception {
        jdbc.update("""
                INSERT INTO subscription (email, status, age, sido, confirm_sent_at, confirm_expires_at, confirm_token_hash)
                VALUES ('t-dg@example.com', 'PENDING', 30, '97', NOW(), NOW() + INTERVAL 1 DAY, REPEAT('a', 64))
                """);

        // 메일 앱의 '구독 취소' 버튼(RFC 8058)과 같은 요청: 쿠키 · CSRF 토큰 없이 form 본문 List-Unsubscribe=One-Click
        mvc.perform(post("/api/v1/subscriptions/unsubscribe").param("t", TOKEN).with(from("10.27.0.1"))
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED).content("List-Unsubscribe=One-Click"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("수신거부되었습니다")));

        Integer left = jdbc.queryForObject("SELECT COUNT(*) FROM subscription WHERE email = 't-dg@example.com'", Integer.class);
        assertEquals(0, left == null ? -1 : left.intValue(), "구독 · 확인 전 신청 모두 지운다(해지 즉시 파기)");

        mvc.perform(post("/api/v1/subscriptions/unsubscribe").param("t", TOKEN).with(from("10.27.0.1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("이미 수신거부")));

        mvc.perform(post("/api/v1/subscriptions/unsubscribe").param("t", "short").with(from("10.27.0.1")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/subscriptions/unsubscribe").with(from("10.27.0.1")))
                .andExpect(status().isBadRequest());

        digestJob.run(true);
        assertEquals(0, mail.sent.size(), "해지한 주소에는 보내지 않는다");
    }

    @Test
    void 확인_기한이_지난_신청만_매일_지운다() {
        jdbc.update("""
                INSERT INTO subscription (email, status, age, sido, confirm_sent_at, confirm_expires_at, confirm_token_hash)
                VALUES ('t-old@example.com', 'PENDING', 25, '97', NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 1 DAY, REPEAT('b', 64)),
                       ('t-new@example.com', 'PENDING', 25, '97', NOW(), NOW() + INTERVAL 1 DAY, REPEAT('c', 64))
                """);

        retentionJob.purge();

        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM subscription WHERE email = 't-old@example.com'", Integer.class).intValue());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM subscription WHERE email = 't-new@example.com'", Integer.class).intValue());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM subscription WHERE email = 't-dg@example.com'", Integer.class).intValue(),
                "확인된 구독은 건드리지 않는다");
    }

    @Test
    void 관리용_API는_토큰이_있어야_하고_지금_보내기를_돌린다() throws Exception {
        mvc.perform(get("/api/v1/admin/subscriptions").with(from("10.27.0.2")))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/admin/subscriptions").header("X-Admin-Token", "test-token").with(from("10.27.0.2")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(1))
                .andExpect(jsonPath("$.pending").value(0));

        mvc.perform(post("/api/v1/admin/subscriptions/digest").header("X-Admin-Token", "test-token").with(from("10.27.0.2")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sent").value(1));
        assertEquals(1, mail.sent.size());
    }
}
