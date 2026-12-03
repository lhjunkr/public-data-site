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

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import kr.hojun.policymatch.mail.FakeEmailSender;
import kr.hojun.policymatch.mail.OutgoingEmail;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * 알림 구독 ① 신청 → 확인 메일 → 확인 (D-032, 12/26 완료 기준: 확인 링크를 클릭해야만 구독 활성).
 *
 *  - 진짜 Resend 대신 가짜 발송기(FakeEmailSender)가 '보내려던 메일'을 기억한다. 테스트는 그 메일 본문에서 링크를 꺼내 확인한다
 *    — 사람이 메일함에서 링크를 여는 것과 같은 경로다.
 *  - 보안 필터를 모두 거친다(springSecurity) — CSRF 토큰 · 쿠키 없이 공개 API 로 동작해야 한다.
 *  - 요청 제한이 테스트끼리 섞이지 않게 테스트마다 다른 IP 를 쓴다.
 *  - 빈 CI DB 에도 있게 시도 코드 '97' 을 테스트 안에서 만든다(끝나면 되돌림).
 */
@SpringBootTest
@Transactional
class SubscriptionApiTest {

    @TestConfiguration
    static class FakeMail {
        @Bean
        @Primary
        FakeEmailSender fakeEmailSender() {
            return new FakeEmailSender();
        }
    }

    private static final Pattern LINK = Pattern.compile("/subscribe-confirm\\.html#t=([A-Za-z0-9_-]{43})");

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeEmailSender mail;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mail.sent.clear();
        mail.fail = false;
        jdbc.update("INSERT INTO region (code, sido, name) VALUES ('97001', '97', '시험구')");
    }

    private static RequestPostProcessor from(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private ResultActions subscribe(String ip, String json) throws Exception {
        return mvc.perform(post("/api/v1/subscriptions").with(from(ip))
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions confirm(String ip, String token) throws Exception {
        return mvc.perform(post("/api/v1/subscriptions/confirm").with(from(ip))
                .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + token + "\"}"));
    }

    private static String body(String email, int age) {
        return "{\"email\":\"" + email + "\",\"age\":" + age + ",\"sido\":\"97\",\"consent\":true}";
    }

    /** 가짜 발송기가 마지막으로 보낸 메일의 글 본문에서 확인 토큰을 꺼낸다 */
    private String tokenFromLastMail() {
        OutgoingEmail last = mail.sent.get(mail.sent.size() - 1);
        Matcher m = LINK.matcher(last.text());
        assertTrue(m.find(), "메일 본문에 확인 링크가 있다: " + last.text());
        return m.group(1);
    }

    private int ageOf(String status, String email) {
        Integer age = jdbc.queryForObject("SELECT age FROM subscription WHERE status = ? AND email = ?",
                Integer.class, status, email);
        return age == null ? -1 : age;
    }

    private int count(String status, String email) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM subscription WHERE status = ? AND email = ?",
                Integer.class, status, email);
        return n == null ? 0 : n;
    }

    @Test
    void 신청하면_202이고_확인_전_한_줄과_확인_메일_한_통이_생긴다() throws Exception {
        subscribe("10.26.0.1", "{\"email\":\"  T-Sub1@Example.com \",\"age\":25,\"sido\":\"97\","
                + "\"income\":3000,\"job\":\"0013003\",\"consent\":true}")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").value(SubscriptionController.ACCEPTED_MESSAGE));

        // 주소는 앞뒤 공백을 빼고 소문자로 저장한다
        assertEquals(1, count("PENDING", "t-sub1@example.com"));
        assertEquals(0, count("ACTIVE", "t-sub1@example.com"));
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT age, sido, income, job, confirm_token_hash, unsubscribe_token, "
                        + "TIMESTAMPDIFF(HOUR, confirm_sent_at, confirm_expires_at) AS hours "
                        + "FROM subscription WHERE email = 't-sub1@example.com'");
        assertEquals(25, ((Number) row.get("age")).intValue());
        assertEquals("97", row.get("sido"));
        assertEquals(3000L, ((Number) row.get("income")).longValue());
        assertEquals("0013003", row.get("job"));
        assertEquals(24L, ((Number) row.get("hours")).longValue(), "확인 링크는 24시간");
        assertNull(row.get("unsubscribe_token"), "확인 전에는 수신거부 토큰이 없다");

        assertEquals(1, mail.sent.size());
        OutgoingEmail sent = mail.sent.get(0);
        assertEquals("t-sub1@example.com", sent.to());
        assertEquals(ConfirmEmail.SUBJECT, sent.subject());
        // 시도 이름은 DB 의 region 표가 아니라 설정(application.yml)의 이름을 쓴다(SidoNames). 시험용 '97' 은 설정에 없어 코드 그대로 나온다.
        // 설정에 있는 시도('11' → 서울)의 이름은 ConfirmEmailTest 가 본다.
        assertTrue(sent.text().contains("25세 · 97 · 연소득 입력함 · 취업 상태 선택함"), "조건 요약: " + sent.text());
        assertFalse(sent.text().contains("3000") || sent.html().contains("3000"), "연소득 값은 메일에 쓰지 않는다");

        // DB 에는 토큰 원문이 아니라 해시만 있다
        String token = tokenFromLastMail();
        assertEquals(SubscribeTokens.sha256Hex(token), row.get("confirm_token_hash"));
        Integer raw = jdbc.queryForObject("SELECT COUNT(*) FROM subscription WHERE confirm_token_hash = ?",
                Integer.class, token);
        assertEquals(0, raw == null ? -1 : raw.intValue());
    }

    @Test
    void 확인_링크를_누르기_전에는_구독이_아니고_누르면_구독이_된다() throws Exception {
        subscribe("10.26.0.2", body("t-sub2@example.com", 30)).andExpect(status().isAccepted());
        assertEquals(0, count("ACTIVE", "t-sub2@example.com"), "신청만으로는 구독이 아니다");

        confirm("10.26.0.2", tokenFromLastMail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").exists());

        assertEquals(1, count("ACTIVE", "t-sub2@example.com"));
        assertEquals(0, count("PENDING", "t-sub2@example.com"));
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT confirm_token_hash, confirm_expires_at, confirmed_at, unsubscribe_token "
                        + "FROM subscription WHERE email = 't-sub2@example.com'");
        assertNull(row.get("confirm_token_hash"), "확인 링크는 한 번만 쓴다");
        assertNull(row.get("confirm_expires_at"));
        assertNotNull(row.get("confirmed_at"), "동의를 확인한 시각");
        assertTrue(String.valueOf(row.get("unsubscribe_token")).matches("[A-Za-z0-9_-]{43}"), "수신거부 토큰이 생긴다");
    }

    @Test
    void 같은_링크를_두_번_누르면_두_번째는_404() throws Exception {
        subscribe("10.26.0.3", body("t-sub3@example.com", 30)).andExpect(status().isAccepted());
        String token = tokenFromLastMail();

        confirm("10.26.0.3", token).andExpect(status().isOk());
        confirm("10.26.0.3", token).andExpect(status().isNotFound());

        assertEquals(1, count("ACTIVE", "t-sub3@example.com"));
    }

    @Test
    void 틀린_토큰은_404_모양이_틀린_토큰은_400() throws Exception {
        confirm("10.26.0.4", SubscribeTokens.newToken()).andExpect(status().isNotFound());
        confirm("10.26.0.4", "short").andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/subscriptions/confirm").with(from("10.26.0.4"))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 기한이_지난_링크는_410이고_그_신청을_지운다() throws Exception {
        subscribe("10.26.0.5", body("t-sub5@example.com", 30)).andExpect(status().isAccepted());
        String token = tokenFromLastMail();
        jdbc.update("UPDATE subscription SET confirm_expires_at = NOW() - INTERVAL 1 MINUTE "
                + "WHERE email = 't-sub5@example.com'");

        confirm("10.26.0.5", token).andExpect(status().isGone());

        assertEquals(0, count("PENDING", "t-sub5@example.com"));
        assertEquals(0, count("ACTIVE", "t-sub5@example.com"));
    }

    @Test
    void 이미_구독_중인_주소의_새_조건은_확인할_때_이전_구독을_대신한다() throws Exception {
        subscribe("10.26.0.6", body("t-sub6@example.com", 25)).andExpect(status().isAccepted());
        confirm("10.26.0.6", tokenFromLastMail()).andExpect(status().isOk());
        // 10분에 1통 제한을 지난 것으로 만든다
        jdbc.update("UPDATE subscription SET confirm_sent_at = NOW() - INTERVAL 11 MINUTE WHERE email = 't-sub6@example.com'");

        subscribe("10.26.0.6", body("t-sub6@example.com", 31)).andExpect(status().isAccepted());
        // 확인 전: 이전 구독(25세)이 그대로 살아 있다 — 남이 내 주소로 신청해도 내 구독이 바뀌지 않는다
        assertEquals(1, count("ACTIVE", "t-sub6@example.com"));
        assertEquals(1, count("PENDING", "t-sub6@example.com"));
        assertEquals(25, ageOf("ACTIVE", "t-sub6@example.com"));

        confirm("10.26.0.6", tokenFromLastMail()).andExpect(status().isOk());

        assertEquals(1, count("ACTIVE", "t-sub6@example.com"), "한 주소에 구독은 하나");
        assertEquals(0, count("PENDING", "t-sub6@example.com"));
        assertEquals(31, ageOf("ACTIVE", "t-sub6@example.com"));
    }

    @Test
    void 같은_주소는_10분_안에_다시_신청해도_메일을_더_보내지_않는다() throws Exception {
        subscribe("10.26.0.7", body("t-sub7@example.com", 30)).andExpect(status().isAccepted());
        String first = tokenFromLastMail();

        subscribe("10.26.0.8", body("t-sub7@example.com", 40))
                .andExpect(status().isAccepted())   // 응답은 같다 — 이미 신청된 주소인지 드러내지 않는다
                .andExpect(jsonPath("$.message").value(SubscriptionController.ACCEPTED_MESSAGE));

        assertEquals(1, mail.sent.size(), "확인 메일은 한 통뿐");
        assertEquals(30, ageOf("PENDING", "t-sub7@example.com"), "조건도 바뀌지 않는다");
        confirm("10.26.0.7", first).andExpect(status().isOk());
    }

    @Test
    void 동의_없음_틀린_주소_틀린_조건_14세_미만은_400이고_메일을_보내지_않는다() throws Exception {
        subscribe("10.26.0.9", "{\"email\":\"t-sub9@example.com\",\"age\":25,\"sido\":\"97\",\"consent\":false}")
                .andExpect(status().isBadRequest());
        subscribe("10.26.0.9", "{\"email\":\"t-sub9@example.com\",\"age\":25,\"sido\":\"97\"}")
                .andExpect(status().isBadRequest());
        subscribe("10.26.0.10", body("not-an-email", 25)).andExpect(status().isBadRequest());
        // 받는 사람을 여럿으로 만들 수 있는 글자(쉼표)는 막는다
        subscribe("10.26.0.10", body("a@example.com,b@example.com", 25)).andExpect(status().isBadRequest());
        subscribe("10.26.0.11", "{\"email\":\"t-sub9@example.com\",\"sido\":\"97\",\"consent\":true}")
                .andExpect(status().isBadRequest());   // 나이 없음
        subscribe("10.26.0.11", "{\"email\":\"t-sub9@example.com\",\"age\":25,\"sido\":\"96\",\"consent\":true}")
                .andExpect(status().isBadRequest());   // 없는 시도
        subscribe("10.26.0.12", body("t-sub9@example.com", 13))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("만 14세 미만은 알림을 구독할 수 없습니다."));

        assertEquals(0, mail.sent.size());
        assertEquals(0, count("PENDING", "t-sub9@example.com"));
    }

    @Test
    void 보이지_않는_칸을_채운_자동_입력은_성공처럼_답하고_저장도_발송도_하지_않는다() throws Exception {
        subscribe("10.26.0.13", "{\"email\":\"t-sub13@example.com\",\"age\":25,\"sido\":\"97\","
                + "\"consent\":true,\"website\":\"http://spam\"}")
                .andExpect(status().isAccepted());

        assertEquals(0, mail.sent.size());
        assertEquals(0, count("PENDING", "t-sub13@example.com"));
    }

    @Test
    void 메일을_보내지_못하면_503이고_신청을_남기지_않는다() throws Exception {
        mail.fail = true;

        subscribe("10.26.0.14", body("t-sub14@example.com", 25)).andExpect(status().isServiceUnavailable());

        assertEquals(0, count("PENDING", "t-sub14@example.com"));
    }

    @Test
    void 같은_IP는_10분에_3번까지() throws Exception {
        for (int i = 1; i <= 3; i++) {
            subscribe("10.26.0.15", body("t-sub15-" + i + "@example.com", 25)).andExpect(status().isAccepted());
        }
        subscribe("10.26.0.15", body("t-sub15-4@example.com", 25)).andExpect(status().isTooManyRequests());
        assertEquals(3, mail.sent.size());
    }

    @Test
    void 발송_설정이_있으면_화면에_알림_받기를_보인다() throws Exception {
        mvc.perform(get("/api/v1/subscriptions/available").with(from("10.26.0.16")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true));
    }
}
