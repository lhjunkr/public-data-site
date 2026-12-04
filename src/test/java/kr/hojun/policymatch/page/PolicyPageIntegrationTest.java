package kr.hojun.policymatch.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import kr.hojun.policymatch.usage.UsageCounter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * 정책 상세 페이지 /p/{id} 통합 테스트: HTTP 요청 → SQL → 템플릿 → HTML 까지 확인한다.
 * 미리보기 봇이 읽는 것은 "처음 받은 HTML" 이므로, 응답 본문에 OG 태그가 그대로 있는지 확인한다.
 * 요청마다 다른 IP 를 써서 상세 요청 제한(1분 30번, 다른 테스트와 같은 카운터)과 섞이지 않게 한다.
 *
 * 배경: docs/decisions.md D-030 · D-035
 */
@SpringBootTest
@Transactional
class PolicyPageIntegrationTest {

    static final String BROWSER =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1";
    /** 카카오톡 링크 미리보기 봇(devtalk.kakao.com 스크랩 체크 리스트). */
    static final String KAKAO = "facebookexternalhit/1.1;kakaotalk-scrap/1.0";

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired UsageCounter counter;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void 온통청년_정책은_OG_태그를_채운_HTML을_주고_noindex를_단다() throws Exception {
        long id = insert("youth", "T-PAGE-YOUTH", "청년 월세 <지원> & 상담", LocalDate.of(2099, 12, 31), true,
                "월세 최대 20만원\\n최대 12개월");
        jdbc.update("INSERT INTO policy_category (policy_id, category_code) VALUES (?, 'housing.rent')", id);

        String html = page(id, KAKAO, "203.0.113.101", status().isOk());

        // 제목은 이스케이프되어 태그가 되지 않는다(XSS 방어 — 템플릿 th:content · th:text)
        assertTrue(html.contains("<meta property=\"og:title\" content=\"청년 월세 &lt;지원&gt; &amp; 상담\">"), html);
        assertFalse(html.contains("<지원>"));
        assertTrue(html.contains("<meta property=\"og:url\" content=\"https://chajaga.com/p/" + id + "\">"));
        assertTrue(html.contains("<link rel=\"canonical\" href=\"https://chajaga.com/p/" + id + "\">"));
        assertTrue(html.contains("<meta property=\"og:image\" content=\"https://chajaga.com/og/default.png\">"));
        assertTrue(html.contains(
                "<meta property=\"og:description\" content=\"주거 · 전월세 | 2099년 12월 31일 마감 | 출처: 온통청년\">"));
        // 온통청년은 색인하지 않는다
        assertTrue(html.contains("<meta name=\"robots\" content=\"noindex\">"));
        // 원문(지원 내용)은 본문에는 있고 미리보기 문구에는 없다. 글자 그대로의 \n 은 줄바꿈이 된다
        assertTrue(html.contains("월세 최대 20만원\n최대 12개월"));
        assertFalse(html.contains("content=\"월세 최대"));
        assertTrue(html.contains("href=\"/go/" + id + "\""));
    }

    @Test
    void 공공데이터포털_출처의_진행_중_공고는_색인을_허용한다() throws Exception {
        long id = insert("kstartup", "T-PAGE-KS", "창업 지원 공고", LocalDate.of(2099, 1, 31), true, null);

        String html = page(id, BROWSER, "203.0.113.102", status().isOk());

        assertFalse(html.contains("name=\"robots\""));
        assertTrue(html.contains("출처: K-Startup"));
    }

    @Test
    void 마감이_지난_공고는_200으로_마감을_보여_주고_색인하지_않는다() throws Exception {
        long id = insert("alio", "T-PAGE-ALIO", "지난 채용 공고", LocalDate.of(2020, 1, 1), true, null);

        String html = page(id, BROWSER, "203.0.113.103", status().isOk());

        assertTrue(html.contains("<meta name=\"robots\" content=\"noindex\">"));
        assertTrue(html.contains("신청이 마감된 공고입니다"));
        assertTrue(html.contains("2020년 1월 1일 신청 마감됨"));
    }

    @Test
    void 없는_정책과_비활성_정책은_404_안내_페이지를_noindex로_준다() throws Exception {
        String missing = page(987_654_321L, BROWSER, "203.0.113.104", status().isNotFound());
        assertTrue(missing.contains("정책을 찾을 수 없습니다"));
        assertTrue(missing.contains("<meta name=\"robots\" content=\"noindex\">"));

        long inactive = insert("youth", "T-PAGE-OFF", "내려간 정책", null, false, null);
        page(inactive, BROWSER, "203.0.113.104", status().isNotFound());
    }

    @Test
    void 숫자가_아닌_주소는_상세_페이지로_가지_않는다() throws Exception {
        mvc.perform(get("/p/abc").with(r -> { r.setRemoteAddr("203.0.113.105"); return r; }))
                .andExpect(status().isNotFound());
    }

    @Test
    void 열람은_정책별_하루_합계로_세고_미리보기_봇은_excluded로_센다() throws Exception {
        counter.flush();
        jdbc.update("DELETE FROM usage_daily");
        long id = insert("myhome", "T-PAGE-MH", "행복주택 모집", null, true, null);

        page(id, BROWSER, "203.0.113.106", status().isOk());
        page(id, KAKAO, "203.0.113.106", status().isOk());

        counter.flush();
        assertEquals(1L, cnt("page", Long.toString(id)));
        assertEquals(1L, cnt("excluded", "page"));
    }

    @Test
    void 같은_IP에서_1분에_30번을_넘으면_429_안내_페이지를_준다() throws Exception {
        long id = insert("cleaneye", "T-PAGE-CE", "지방공공기관 채용", null, true, null);
        for (int i = 0; i < 30; i++) {
            page(id, BROWSER, "203.0.113.107", status().isOk());
        }
        String html = page(id, BROWSER, "203.0.113.107", status().isTooManyRequests());
        assertTrue(html.contains("1분에 30번까지"));

        // 다른 사용자(IP)는 영향을 받지 않는다
        page(id, BROWSER, "203.0.113.108", status().isOk());
    }

    // ---- 마감일 캘린더 파일 ----

    @Test
    void 마감일이_있는_정책은_캘린더_파일을_text_calendar로_내려준다() throws Exception {
        long id = insert("alio", "T-ICS-ALIO", "기간제 채용, 공고", LocalDate.of(2099, 12, 31), true, null);

        MvcResult result = mvc.perform(get("/p/{id}/deadline.ics", id)
                        .header("User-Agent", BROWSER)
                        .with(r -> { r.setRemoteAddr("203.0.113.121"); return r; }))
                .andExpect(status().isOk())
                .andReturn();

        String type = result.getResponse().getContentType();
        assertTrue(type != null && type.startsWith("text/calendar"), type);
        assertEquals("attachment; filename=\"chajaga-deadline-" + id + ".ics\"",
                result.getResponse().getHeader("Content-Disposition"));
        assertEquals("noindex", result.getResponse().getHeader("X-Robots-Tag"));

        String ics = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(ics.contains("\r\nDTSTART;VALUE=DATE:20991231\r\n"));
        assertTrue(ics.contains("\r\nSUMMARY:[마감] 기간제 채용\\, 공고\r\n"));
        assertTrue(ics.contains("\r\nURL:https://chajaga.com/p/" + id + "\r\n"));
    }

    @Test
    void 상시_마감_지남_없는_정책은_캘린더_파일이_404() throws Exception {
        long always = insert("youth", "T-ICS-ALWAYS", "상시 정책", null, true, null);
        long closed = insert("alio", "T-ICS-CLOSED", "지난 공고", LocalDate.of(2020, 1, 1), true, null);

        for (long id : new long[] {always, closed, 987_654_321L}) {
            mvc.perform(get("/p/{id}/deadline.ics", id).with(r -> { r.setRemoteAddr("203.0.113.122"); return r; }))
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void 캘린더_파일을_받은_횟수를_정책별로_센다() throws Exception {
        counter.flush();
        jdbc.update("DELETE FROM usage_daily");
        long id = insert("kstartup", "T-ICS-KS", "창업 공고", LocalDate.of(2099, 6, 30), true, null);

        mvc.perform(get("/p/{id}/deadline.ics", id).header("User-Agent", BROWSER)
                        .with(r -> { r.setRemoteAddr("203.0.113.123"); return r; }))
                .andExpect(status().isOk());

        counter.flush();
        assertEquals(1L, cnt("ics", Long.toString(id)));
    }

    @Test
    void 상세_페이지는_마감일이_있을_때만_캘린더_링크를_보이고_즐겨찾기_값을_담는다() throws Exception {
        long withEnd = insert("alio", "T-ICS-PAGE1", "채용 공고", LocalDate.of(2099, 12, 31), true, null);
        long always = insert("myhome", "T-ICS-PAGE2", "상시 공고", null, true, null);

        String html = page(withEnd, BROWSER, "203.0.113.124", status().isOk());
        assertTrue(html.contains("href=\"/p/" + withEnd + "/deadline.ics\""));
        assertTrue(html.contains("https://calendar.google.com/calendar/render?action=TEMPLATE"));
        assertTrue(html.contains("data-fav-id=\"" + withEnd + "\""));
        assertTrue(html.contains("data-fav-end=\"2099-12-31\""));
        assertTrue(html.contains("data-fav-source=\"alio\""));
        assertTrue(html.contains("<script src=\"/js/favorites.js"));

        String noCalendar = page(always, BROWSER, "203.0.113.124", status().isOk());
        assertFalse(noCalendar.contains("deadline.ics"));
        assertFalse(noCalendar.contains("data-fav-end="));
    }

    // ---- 도우미 ----

    private long insert(String source, String no, String title, LocalDate end, boolean active, String support) {
        jdbc.update("""
                INSERT INTO policy (policy_no, source, title, category_large, category_medium, support_content,
                                    apply_end_date, apply_url, active, view_count)
                VALUES (?, ?, ?, '시험 대분류', '시험 중분류', ?, ?, 'https://apply.example.go.kr/a', ?, 0)
                """, no, source, title, support, end, active);
        return jdbc.queryForObject("SELECT id FROM policy WHERE source = ? AND policy_no = ?", Long.class, source, no);
    }

    private String page(long id, String userAgent, String ip, ResultMatcher expected) throws Exception {
        MvcResult result = mvc.perform(get("/p/{id}", id)
                        .header("User-Agent", userAgent)
                        .with(r -> { r.setRemoteAddr(ip); return r; }))
                .andExpect(expected)
                .andReturn();
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private long cnt(String metric, String dim) {
        return jdbc.queryForObject(
                "SELECT COALESCE(SUM(cnt), 0) FROM usage_daily WHERE stat_date = ? AND metric = ? AND dim = ?",
                Long.class, counter.today(), metric, dim);
    }
}
