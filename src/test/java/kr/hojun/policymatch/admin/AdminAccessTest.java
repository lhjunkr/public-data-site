package kr.hojun.policymatch.admin;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oauth2Login;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import kr.hojun.policymatch.collect.Source;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * 관리 경로(관리 API · 관리자 화면)는 ADMIN 역할만 연다 — 12/28 완료 기준 "일반 회원은 403 · 관리자만 동작".
 *
 *  - 비로그인 → 401 (세션을 만들지 않는다)
 *  - 카카오 로그인한 일반 회원 → 403
 *  - 관리자(ROLE_ADMIN) → 200. 세션 쿠키로 들어오므로 POST 에는 CSRF 토큰이 필요하다
 *  - X-Admin-Token → 그 요청만 ADMIN. 세션 · 쿠키를 만들지 않고 CSRF 검사도 받지 않는다. 틀리면 401 로 끝난다
 *
 * 관리자 목록에 시험용 회원번호를 넣어 별도 컨텍스트로 띄운다. 이 테스트가 csrf() 를 쓰므로
 * 다른 테스트와 컨텍스트를 나누는 편이 안전하다(SecurityRulesTest 의 csrf() 주의 참고).
 *
 * 배경: docs/decisions.md D-036
 */
@SpringBootTest(properties = {"admin.token=test-token", "admin.kakao-member-nos=4321098765"})
class AdminAccessTest {

    /** 존재하지 않을 정책 번호. 보안을 통과하면 404, 막히면 401 · 403 이므로 어디서 멈췄는지 구별된다. */
    private static final long NO_SUCH_POLICY = 987_654_321_000L;

    @Autowired WebApplicationContext context;
    @Autowired AdminMembers adminMembers;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    /** 카카오로 로그인한 일반 회원 */
    private static RequestPostProcessor member() {
        return oauth2Login().authorities(new SimpleGrantedAuthority("ROLE_USER"));
    }

    /** 카카오로 로그인한 관리자(회원번호가 관리자 목록에 있음) */
    private static RequestPostProcessor admin() {
        return oauth2Login().authorities(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    private static ResultMatcher noSession() {
        return result -> assertNull(result.getRequest().getSession(false), "세션(쿠키)이 생겼다");
    }

    private static ResultMatcher noStore() {
        return header().string("Cache-Control", "no-store");
    }

    @Test
    void 설정의_회원번호가_관리자_목록에_들어간다() {
        assertTrue(adminMembers.contains("4321098765"));
        assertFalse(adminMembers.contains("1234"));
    }

    @Test
    void 비로그인은_관리자_화면과_관리_API가_401이고_세션을_만들지_않는다() throws Exception {
        mvc.perform(get("/admin.html")).andExpect(status().isUnauthorized()).andExpect(noSession());
        mvc.perform(get("/api/v1/admin/sources")).andExpect(status().isUnauthorized()).andExpect(noSession());
        mvc.perform(get("/api/v1/admin/feedback")).andExpect(status().isUnauthorized()).andExpect(noSession());
    }

    @Test
    void 일반_회원은_403() throws Exception {
        mvc.perform(get("/admin.html").with(member())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/sources").with(member())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/feedback").with(member())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/policies/hidden").with(member())).andExpect(status().isForbidden());
        // CSRF 토큰까지 갖춰도 역할이 없으면 403 이다
        mvc.perform(post("/api/v1/admin/policies/{id}/hide", NO_SUCH_POLICY).with(member()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"시험\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 관리자는_화면과_4기능_API를_쓴다() throws Exception {
        // 정적 파일 응답에는 charset 이 없어 MockMvc 가 본문을 ISO-8859-1 로 읽는다(한글이 깨짐).
        // 그래서 한글 제목 대신 화면 스크립트가 부르는 주소(ASCII)로 '관리자 화면이 왔다'를 확인한다
        mvc.perform(get("/admin.html").with(admin()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/api/v1/admin/sources")))
                .andExpect(noStore());
        // 1. 소스별 수집 현황
        mvc.perform(get("/api/v1/admin/sources").with(admin()))
                .andExpect(status().isOk())
                .andExpect(noStore())
                .andExpect(jsonPath("$.sources.length()").value(Source.values().length))
                .andExpect(jsonPath("$.sources[0].code").value("youth"))
                .andExpect(jsonPath("$.sources[0].label").value("온통청년"));
        // 2. 피드백 목록
        mvc.perform(get("/api/v1/admin/feedback").with(admin())).andExpect(status().isOk()).andExpect(noStore());
        // 4. 정책 숨김(목록 · 찾기)
        mvc.perform(get("/api/v1/admin/policies/hidden").with(admin())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/policies").param("q", "청년").with(admin())).andExpect(status().isOk());
        // 3. 수동 수집은 외부 API 를 부르므로 여기서 실행하지 않는다. 없는 출처로 보안 통과(400)만 확인한다
        mvc.perform(post("/api/v1/admin/refresh").param("source", "nope").with(admin()).with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("UNKNOWN_SOURCE"));
    }

    @Test
    void 관리자라도_세션으로_보내는_POST는_CSRF_토큰이_있어야_한다() throws Exception {
        mvc.perform(post("/api/v1/admin/policies/{id}/hide", NO_SUCH_POLICY).with(admin())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"시험\"}"))
                .andExpect(status().isForbidden());
        // 토큰이 있으면 보안을 지나 컨트롤러까지 간다(없는 정책이라 404)
        mvc.perform(post("/api/v1/admin/policies/{id}/hide", NO_SUCH_POLICY).with(admin()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"시험\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value(containsString("없는 정책")));
    }

    @Test
    void 관리_토큰은_그_요청만_ADMIN이고_세션과_CSRF가_필요_없다() throws Exception {
        mvc.perform(get("/api/v1/admin/sources").header(AdminTokenFilter.HEADER, "test-token"))
                .andExpect(status().isOk())
                .andExpect(noStore())
                .andExpect(noSession());
        mvc.perform(post("/api/v1/admin/policies/{id}/hide", NO_SUCH_POLICY).header(AdminTokenFilter.HEADER, "test-token")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"시험\"}"))
                .andExpect(status().isNotFound())
                .andExpect(noSession());
    }

    @Test
    void 틀린_토큰은_세션이_관리자여도_401로_끝난다() throws Exception {
        mvc.perform(get("/api/v1/admin/sources").header(AdminTokenFilter.HEADER, "wrong"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("ADMIN_TOKEN_INVALID"));
        mvc.perform(get("/api/v1/admin/sources").header(AdminTokenFilter.HEADER, "wrong").with(member()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/sources").header(AdminTokenFilter.HEADER, "wrong").with(admin()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 관리_경로가_아닌_곳의_토큰_헤더는_아무_일도_하지_않는다() throws Exception {
        // 공개 화면에 헤더를 붙여 와도 ADMIN 이 되지 않고, 틀린 값이어도 401 을 내지 않는다
        mvc.perform(get("/api/v1/categories").header(AdminTokenFilter.HEADER, "wrong"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Cache-Control"));
    }
}
