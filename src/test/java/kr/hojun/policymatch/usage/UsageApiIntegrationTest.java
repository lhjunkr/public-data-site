package kr.hojun.policymatch.usage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kr.hojun.policymatch.category.CategoryCatalog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * 사용 지표 통합 테스트: HTTP 요청 → 메모리에서 세기 → flush → usage_daily 의 하루 합계까지 확인한다.
 * 예약 저장(1분)은 build.gradle 에서 꺼 두고 flush() 를 직접 부른다. 쓰기가 이 테스트 트랜잭션 안에서 일어나므로 끝나면 롤백된다.
 */
@SpringBootTest(properties = "admin.token=test-token")
@Transactional
class UsageApiIntegrationTest {

    static final String BROWSER =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired UsageCounter counter;
    @Autowired CategoryCatalog catalog;

    MockMvc mvc;
    long policyId;
    long badLinkId;

    @BeforeEach
    void setUp() {
        // 관리 API 의 권한은 시큐리티 규칙이 확인하므로(D-036) 보안 필터를 거쳐 부른다
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        // 다른 테스트가 메모리에 남긴 값을 먼저 비운다(이 트랜잭션 안에서 써지고 끝나면 롤백된다). 그 뒤 테이블을 비운다
        counter.flush();
        jdbc.update("DELETE FROM usage_daily");

        jdbc.update("INSERT INTO region (code, sido, name) VALUES ('99001','99','시험구1')");
        jdbc.update("""
                INSERT INTO policy (policy_no, title, age_limit_yn, min_age, max_age, view_count, apply_url, ref_url)
                VALUES ('T-USAGE', 'T-USAGE', 'N', 19, 39, 0,
                        'https://apply.example.go.kr/a?b=1', 'https://ref.example.go.kr/공고 1')
                """);
        policyId = jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = 'T-USAGE'", Long.class);
        jdbc.update("INSERT INTO policy_sido (policy_id, sido) VALUES (?, '99')", policyId);
        jdbc.update("INSERT INTO policy_category (policy_id, category_code) VALUES (?, ?)",
                policyId, catalog.openChipCodes().get(0));

        jdbc.update("""
                INSERT INTO policy (policy_no, title, age_limit_yn, min_age, max_age, view_count, apply_url)
                VALUES ('T-USAGE-BAD', 'T-USAGE-BAD', 'N', 0, 0, 0, 'javascript:alert(1)')
                """);
        badLinkId = jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = 'T-USAGE-BAD'", Long.class);
    }

    @Test
    void 검색은_시도별_하루_합계로_쌓이고_0건이면_search_empty_에도_더한다() throws Exception {
        search("{\"age\":25,\"sido\":\"99\"}", BROWSER).andExpect(status().isOk()).andExpect(jsonPath("$.count").value(1));
        search("{\"age\":25,\"sido\":\"99\"}", BROWSER).andExpect(status().isOk());
        search("{\"age\":50,\"sido\":\"99\"}", BROWSER).andExpect(status().isOk()).andExpect(jsonPath("$.count").value(0));

        counter.flush();
        assertEquals(3L, cnt("search", "99"));
        assertEquals(1L, cnt("search_empty", "99"));
    }

    @Test
    void 잘못된_검색은_세지_않고_사람이_아닌_검색은_excluded_로만_센다() throws Exception {
        search("{\"sido\":\"99\"}", BROWSER).andExpect(status().isBadRequest());
        search("{\"age\":25,\"sido\":\"99\"}", "Grafana k6/1.0.0").andExpect(status().isOk());
        search("{\"age\":25,\"sido\":\"99\"}", null).andExpect(status().isOk());

        counter.flush();
        assertEquals(0L, cnt("search", "99"));
        assertEquals(2L, cnt("excluded", "search"));
    }

    @Test
    void 신청하기는_저장된_주소로_302를_주고_정책별로_센다() throws Exception {
        mvc.perform(get("/go/{id}", policyId).header("User-Agent", BROWSER))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://apply.example.go.kr/a?b=1"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("X-Robots-Tag", "noindex, nofollow"));
        mvc.perform(get("/go/{id}", policyId).param("to", "ref").header("User-Agent", BROWSER))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://ref.example.go.kr/%EA%B3%B5%EA%B3%A0%201"));

        counter.flush();
        assertEquals(1L, cnt("apply", Long.toString(policyId)));
        assertEquals(1L, cnt("ref", Long.toString(policyId)));
    }

    @Test
    void 없는_정책_보낼_주소가_없는_정책_잘못된_to는_보내지_않고_세지_않는다() throws Exception {
        mvc.perform(get("/go/{id}", 987_654_321L).header("User-Agent", BROWSER)).andExpect(status().isNotFound());
        mvc.perform(get("/go/{id}", badLinkId).header("User-Agent", BROWSER)).andExpect(status().isNotFound());
        mvc.perform(get("/go/{id}", badLinkId).param("to", "ref").header("User-Agent", BROWSER))
                .andExpect(status().isNotFound());
        mvc.perform(get("/go/{id}", policyId).param("to", "https://evil.example").header("User-Agent", BROWSER))
                .andExpect(status().isBadRequest());

        counter.flush();
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM usage_daily", Long.class));
    }

    @Test
    void 탭과_칩은_화면에_있는_코드만_센다() throws Exception {
        String tab = catalog.openTabs().get(0).code();
        String chip = catalog.openChipCodes().get(0);
        mvc.perform(post("/api/v1/usage/tab").param("code", "all").header("User-Agent", BROWSER))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/usage/tab").param("code", tab).header("User-Agent", BROWSER))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/usage/tab").param("code", chip).header("User-Agent", BROWSER))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/usage/tab").param("code", "아무말").header("User-Agent", BROWSER))
                .andExpect(status().isBadRequest());

        counter.flush();
        assertEquals(1L, cnt("tab", "all"));
        assertEquals(1L, cnt("tab", tab));
        assertEquals(1L, cnt("tab", chip));
        assertEquals(3L, jdbc.queryForObject("SELECT COALESCE(SUM(cnt), 0) FROM usage_daily", Long.class));
    }

    @Test
    void 관리_API는_토큰이_있어야_하고_메모리의_값까지_보여_준다() throws Exception {
        mvc.perform(get("/api/v1/admin/usage")).andExpect(status().isUnauthorized());

        search("{\"age\":25,\"sido\":\"99\"}", BROWSER).andExpect(status().isOk());
        mvc.perform(get("/go/{id}", policyId).header("User-Agent", BROWSER)).andExpect(status().isFound());

        // flush 를 부르지 않아도 조회가 먼저 DB 에 쓴다
        mvc.perform(get("/api/v1/admin/usage").header("X-Admin-Token", "test-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.flushedNow").value(2))
                .andExpect(jsonPath("$.days[0].date").value(counter.today().toString()))
                .andExpect(jsonPath("$.days[0].totals.search").value(1))
                .andExpect(jsonPath("$.days[0].totals.apply").value(1))
                .andExpect(jsonPath("$.days[0].detail.search['99']").value(1));

        mvc.perform(get("/api/v1/admin/usage").param("days", "91").header("X-Admin-Token", "test-token"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 같은_칸은_여러_번_써도_더해진다() throws Exception {
        mvc.perform(post("/api/v1/usage/tab").param("code", "all").header("User-Agent", BROWSER));
        counter.flush();
        mvc.perform(post("/api/v1/usage/tab").param("code", "all").header("User-Agent", BROWSER));
        mvc.perform(post("/api/v1/usage/tab").param("code", "all").header("User-Agent", BROWSER));
        counter.flush();

        assertEquals(3L, cnt("tab", "all"));
        assertEquals(1L, jdbc.queryForObject(
                "SELECT COUNT(*) FROM usage_daily WHERE metric = 'tab' AND dim = 'all'", Long.class));
    }

    private ResultActions search(String json, String userAgent) throws Exception {
        var request = post("/api/v1/policies/match")
                .with(r -> { r.setRemoteAddr("203.0.113.90"); return r; })
                .contentType(MediaType.APPLICATION_JSON)
                .content(json);
        if (userAgent != null) {
            request.header("User-Agent", userAgent);
        }
        return mvc.perform(request);
    }

    private long cnt(String metric, String dim) {
        return jdbc.queryForObject(
                "SELECT COALESCE(SUM(cnt), 0) FROM usage_daily WHERE stat_date = ? AND metric = ? AND dim = ?",
                Long.class, counter.today(), metric, dim);
    }
}
