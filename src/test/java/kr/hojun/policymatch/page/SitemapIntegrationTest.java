package kr.hojun.policymatch.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * /sitemap.xml · /robots.txt 통합 테스트: DB → 색인 규칙 → XML 까지 확인한다.
 * 로컬 DB 에는 실제 정책이 들어 있으므로 전체 개수가 아니라 "넣은 정책이 들어가는가 / 빠지는가"만 본다.
 *
 * 배경: docs/decisions.md D-030 · D-037
 */
@SpringBootTest
@Transactional
class SitemapIntegrationTest {

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void 색인을_허용한_정책만_sitemap에_들어간다() throws Exception {
        long open = insert("kstartup", "T-SM-OPEN", LocalDate.of(2099, 1, 31), true);
        long always = insert("myhome", "T-SM-ALWAYS", null, true);
        long youth = insert("youth", "T-SM-YOUTH", LocalDate.of(2099, 1, 31), true);
        long closed = insert("alio", "T-SM-CLOSED", LocalDate.of(2020, 1, 1), true);
        long inactive = insert("cleaneye", "T-SM-OFF", null, false);
        long hidden = insert("kstartup", "T-SM-HIDDEN", null, true);
        jdbc.update("UPDATE policy SET hidden = TRUE, hidden_reason = '시험', hidden_at = NOW() WHERE id = ?", hidden);

        MvcResult result = mvc.perform(get("/sitemap.xml")).andExpect(status().isOk()).andReturn();
        String xml = result.getResponse().getContentAsString(StandardCharsets.UTF_8);

        String type = result.getResponse().getContentType();
        assertTrue(type != null && type.startsWith("application/xml"), type);
        assertEquals("max-age=3600, public", result.getResponse().getHeader("Cache-Control"));
        SitemapXmlTest.parse(xml);   // XML 로 읽히는가

        assertTrue(xml.contains("<loc>https://chajaga.com/</loc>"));
        assertTrue(xml.contains(loc(open)), "진행 중 공고");
        assertTrue(xml.contains(loc(always)), "상시 공고");
        assertFalse(xml.contains(loc(youth)), "온통청년은 noindex 라 넣지 않는다");
        assertFalse(xml.contains(loc(closed)), "마감 지난 공고는 noindex 라 넣지 않는다");
        assertFalse(xml.contains(loc(inactive)), "비활성은 404");
        assertFalse(xml.contains(loc(hidden)), "숨김은 404");
    }

    @Test
    void sitemap에_넣은_정책의_상세_페이지에는_noindex가_없다() throws Exception {
        long open = insert("alio", "T-SM-PAGE", LocalDate.of(2099, 6, 30), true);

        String xml = mvc.perform(get("/sitemap.xml")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertTrue(xml.contains(loc(open)));

        String html = mvc.perform(get("/p/{id}", open).header("User-Agent", PolicyPageIntegrationTest.BROWSER).with(r -> { r.setRemoteAddr("203.0.113.131"); return r; }))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertFalse(html.contains("name=\"robots\""), "sitemap 과 상세 페이지가 같은 규칙을 쓴다");
    }

    @Test
    void robots_txt는_sitemap_위치를_알리고_상세_페이지는_막지_않는다() throws Exception {
        String robots = mvc.perform(get("/robots.txt"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertTrue(robots.contains("Sitemap: https://chajaga.com/sitemap.xml"));
        assertTrue(robots.contains("Disallow: /go/"));
        assertFalse(robots.contains("Disallow: /p/"), "막으면 noindex 를 못 읽고 미리보기도 사라진다(D-030)");
    }

    // ---- 도우미 ----

    private long insert(String source, String no, LocalDate end, boolean active) {
        jdbc.update("""
                INSERT INTO policy (policy_no, source, title, category_large, category_medium,
                                    apply_end_date, apply_url, active, view_count)
                VALUES (?, ?, '시험 공고', '시험 대분류', '시험 중분류', ?, 'https://apply.example.go.kr/a', ?, 0)
                """, no, source, end, active);
        return jdbc.queryForObject("SELECT id FROM policy WHERE source = ? AND policy_no = ?", Long.class, source, no);
    }

    private static String loc(long id) {
        return "<loc>https://chajaga.com/p/" + id + "</loc>";
    }
}
