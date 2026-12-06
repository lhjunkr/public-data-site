package kr.hojun.policymatch.admin;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.Map;
import kr.hojun.policymatch.collect.Source;
import kr.hojun.policymatch.match.MatchResultCache;
import kr.hojun.policymatch.normalize.PolicyRow;
import kr.hojun.policymatch.normalize.PolicyStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * 정책 숨김(D-036)과 소스별 수집 현황. 관리 토큰으로 부른다(권한 규칙 자체는 AdminAccessTest).
 *
 * 숨기면 검색 · 상세 API · 상세 페이지 · 신청처 이동에서 빠지고, 풀면 돌아온다.
 * 매일 정규화(UPSERT)가 같은 정책을 다시 써도 숨김은 남는다 — active 와 따로 둔 이유다.
 * 실제 MySQL 에 쓰고 테스트가 끝나면 롤백한다.
 *
 * 배경: docs/decisions.md D-036
 */
@SpringBootTest(properties = "admin.token=test-token")
@Transactional
class AdminPolicyApiTest {

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired PolicyStore policyStore;
    @Autowired MatchResultCache cache;

    MockMvc mvc;
    long id;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

        // PolicyMatchApiIntegrationTest 와 같은 시험용 시도(99) · 정책 하나: 25세 · 시도 99 로 검색하면 나온다
        jdbc.update("INSERT INTO region (code, sido, name) VALUES ('99001','99','시험구1')");
        jdbc.update("""
                INSERT INTO policy (policy_no, title, age_limit_yn, min_age, max_age, view_count,
                                    apply_start_date, apply_end_date, apply_url)
                VALUES ('T-ADMIN', 'T-ADMIN 월세 100%_특별', 'N', 19, 39, 0,
                        '2026-01-01', '2099-12-31', 'https://example.com/apply')
                """);
        id = jdbc.queryForObject("SELECT id FROM policy WHERE source = 'youth' AND policy_no = 'T-ADMIN'", Long.class);
        jdbc.update("INSERT INTO policy_sido (policy_id, sido) VALUES (?, '99')", id);
        jdbc.update("INSERT INTO policy_category (policy_id, category_code) VALUES (?, 'housing.rent')", id);
    }

    private static RequestPostProcessor from(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    private static MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request) {
        return request.header(AdminTokenFilter.HEADER, "test-token");
    }

    private void hide(String reason) throws Exception {
        mvc.perform(admin(post("/api/v1/admin/policies/{id}/hide", id))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + reason + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(Math.toIntExact(id)))
                .andExpect(jsonPath("$.hidden").value(true))
                .andExpect(jsonPath("$.hiddenReason").value(reason));
    }

    private void expectSearchCount(String ip, int count) throws Exception {
        mvc.perform(post("/api/v1/policies/match").with(from(ip))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"age\":25,\"sido\":\"99\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(count));
    }

    @Test
    void 숨기면_검색_상세_이동에서_빠지고_풀면_돌아온다() throws Exception {
        expectSearchCount("10.36.0.1", 1);

        hide("신청 주소가 다른 공고로 연결됨");

        expectSearchCount("10.36.0.1", 0);
        mvc.perform(get("/api/v1/policies/{id}", id).with(from("10.36.0.1"))).andExpect(status().isNotFound());
        mvc.perform(get("/p/{id}", id).with(from("10.36.0.2"))).andExpect(status().isNotFound());
        mvc.perform(get("/go/{id}", id).with(from("10.36.0.1"))).andExpect(status().isNotFound());
        mvc.perform(admin(get("/api/v1/admin/policies/hidden")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(Math.toIntExact(id)))
                .andExpect(jsonPath("$[0].hiddenAt").isNotEmpty());

        mvc.perform(admin(post("/api/v1/admin/policies/{id}/unhide", id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(false))
                .andExpect(jsonPath("$.hiddenReason").isEmpty());

        expectSearchCount("10.36.0.1", 1);
        mvc.perform(get("/go/{id}", id).with(from("10.36.0.1"))).andExpect(status().isFound());
    }

    @Test
    void 매일_정규화가_같은_정책을_다시_써도_숨김은_남는다() throws Exception {
        hide("내용 확인 중");

        // 정규화가 쓰는 것과 같은 UPSERT. 원본에 다시 나타난 정책이라 active 는 TRUE 로, 제목은 새 값으로 바뀐다
        policyStore.upsert(Source.YOUTH, new PolicyRow("T-ADMIN", "T-ADMIN 새 제목", null, null, 19, 39, "N",
                null, null, null, null, null, null, null, null, null, null, null,
                LocalDate.of(2026, 1, 1), LocalDate.of(2099, 12, 31), "https://example.com/apply", null, null, 0));

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT title, active, hidden, hidden_reason FROM policy WHERE id = ?", id);
        assertEquals("T-ADMIN 새 제목", row.get("title"));
        assertEquals(true, row.get("active"));
        assertEquals(true, row.get("hidden"), "정규화가 숨김을 풀었다");
        assertEquals("내용 확인 중", row.get("hidden_reason"));
        expectSearchCount("10.36.0.3", 0);
    }

    @Test
    void 숨김과_해제는_updated_at을_바꾸지_않는다() throws Exception {
        jdbc.update("UPDATE policy SET updated_at = '2026-01-02 03:04:05' WHERE id = ?", id);
        hide("시험");
        mvc.perform(admin(post("/api/v1/admin/policies/{id}/unhide", id))).andExpect(status().isOk());
        assertEquals("2026-01-02 03:04:05", jdbc.queryForObject(
                "SELECT DATE_FORMAT(updated_at, '%Y-%m-%d %H:%i:%s') FROM policy WHERE id = ?", String.class, id));
    }

    @Test
    void 숨기면_매칭_결과_캐시를_비운다() throws Exception {
        long before = cache.stats().generation();
        hide("시험");
        assertEquals(before + 1, cache.stats().generation());
    }

    @Test
    void 사유가_없거나_길면_400이고_없는_정책은_404() throws Exception {
        mvc.perform(admin(post("/api/v1/admin/policies/{id}/hide", id))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("사유")));
        mvc.perform(admin(post("/api/v1/admin/policies/{id}/hide", id)))
                .andExpect(status().isBadRequest());
        mvc.perform(admin(post("/api/v1/admin/policies/{id}/hide", id))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + "가".repeat(AdminPolicyController.REASON_MAX + 1) + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(admin(post("/api/v1/admin/policies/{id}/hide", 987_654_321_000L))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"시험\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(containsString("없는 정책")));
        assertEquals(false, jdbc.queryForObject("SELECT hidden FROM policy WHERE id = ?", Boolean.class, id));
    }

    @Test
    void 찾기는_번호_원본번호_제목으로_하고_퍼센트는_글자_그대로_찾는다() throws Exception {
        mvc.perform(admin(get("/api/v1/admin/policies").param("q", String.valueOf(id))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(Math.toIntExact(id)))
                .andExpect(jsonPath("$[0].sourceLabel").value("온통청년"));
        mvc.perform(admin(get("/api/v1/admin/policies").param("q", "T-ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].policyNo").value("T-ADMIN"));
        // % · _ 를 와일드카드로 해석하면 모든 정책이 걸린다. 글자 그대로 찾으면 이 정책만 걸린다
        mvc.perform(admin(get("/api/v1/admin/policies").param("q", "100%_특")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(Math.toIntExact(id)));
        mvc.perform(admin(get("/api/v1/admin/policies").param("q", "  ")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 수집_현황은_출처별_최근_실행과_마지막_성공을_따로_보여_준다() throws Exception {
        // 2099년 기록은 실제 기록보다 늦으므로 '가장 최근'이 된다
        jdbc.update("""
                INSERT INTO collect_run (source, started_at, finished_at, status, tot_count, items_seen)
                VALUES ('kstartup', '2099-01-01 04:20:00', '2099-01-01 04:20:03', 'SUCCESS', 120, 120)
                """);
        jdbc.update("""
                INSERT INTO collect_run (source, started_at, finished_at, status, message)
                VALUES ('kstartup', '2099-01-02 04:20:00', '2099-01-02 04:20:01', 'FAILED', 'T-FAIL 403')
                """);
        hide("시험");
        int hiddenYouth = jdbc.queryForObject(
                "SELECT COUNT(*) FROM policy WHERE source = 'youth' AND hidden = TRUE", Integer.class);

        mvc.perform(admin(get("/api/v1/admin/sources")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.running").isEmpty())
                .andExpect(jsonPath("$.sources[0].code").value("youth"))
                .andExpect(jsonPath("$.sources[0].hiddenPolicies").value(hiddenYouth))
                .andExpect(jsonPath("$.sources[1].code").value("kstartup"))
                .andExpect(jsonPath("$.sources[1].lastSuccessAt").value("2099-01-01 04:20"))
                .andExpect(jsonPath("$.sources[1].lastRun.status").value("FAILED"))
                .andExpect(jsonPath("$.sources[1].lastRun.startedAt").value("2099-01-02 04:20:00"))
                .andExpect(jsonPath("$.sources[1].lastRun.message").value("T-FAIL 403"))
                .andExpect(jsonPath("$.recentRuns[0].message").value("T-FAIL 403"))
                .andExpect(jsonPath("$.recentRuns[1].itemsSeen").value(120));
        assertTrue(hiddenYouth >= 1);
    }
}
