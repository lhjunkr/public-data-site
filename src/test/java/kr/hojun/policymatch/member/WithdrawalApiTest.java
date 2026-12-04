package kr.hojun.policymatch.member;

import static kr.hojun.policymatch.member.MemberTestSupport.count;
import static kr.hojun.policymatch.member.MemberTestSupport.from;
import static kr.hojun.policymatch.member.MemberTestSupport.insertPolicy;
import static kr.hojun.policymatch.member.MemberTestSupport.kakaoUser;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * 회원 탈퇴 DELETE /api/v1/me. 기준: 탈퇴 즉시 파기, 탈퇴 후 회원 데이터 0건.
 * 테스트에서는 어드민 키를 비워(build.gradle) 카카오 연결 끊기를 부르지 않는다. 그 부분은 KakaoUnlinkClientTest 가 확인한다.
 *
 * 배경: docs/decisions.md D-031
 */
@SpringBootTest
@Transactional
class WithdrawalApiTest {

    static final String NO = "9000000002";

    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberStore members;
    @Autowired FavoriteStore favorites;

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void 탈퇴하면_회원과_즐겨찾기가_0건이_되고_세션과_쿠키를_지운다() throws Exception {
        long memberId = members.ensure("kakao", NO);
        favorites.add(memberId, insertPolicy(jdbc, "T-WD1", "T-WD 1", "2099-12-31"));
        favorites.add(memberId, insertPolicy(jdbc, "T-WD2", "T-WD 2", "2099-12-31"));
        assertEquals(2, count(jdbc, "SELECT COUNT(*) FROM member_favorite WHERE member_id = ?", memberId));

        MockHttpSession session = new MockHttpSession();
        mvc.perform(delete("/api/v1/me").session(session).with(kakaoUser(NO)).with(csrf()).with(from("198.51.100.41")))
                .andExpect(status().isNoContent())
                .andExpect(cookie().maxAge("JSESSIONID", 0));

        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM member WHERE provider = 'kakao' AND provider_user_id = ?", NO));
        assertEquals(0, count(jdbc, "SELECT COUNT(*) FROM member_favorite WHERE member_id = ?", memberId));
        assertTrue(session.isInvalid());
    }

    @Test
    void CSRF_토큰이_없으면_403이고_아무것도_지우지_않는다() throws Exception {
        members.ensure("kakao", NO);
        mvc.perform(delete("/api/v1/me").with(kakaoUser(NO)).with(from("198.51.100.42")))
                .andExpect(status().isForbidden());
        assertEquals(1, count(jdbc, "SELECT COUNT(*) FROM member WHERE provider = 'kakao' AND provider_user_id = ?", NO));
    }

    @Test
    void 비로그인은_탈퇴할_수_없다() throws Exception {
        // 토큰 없이: CSRF 가 먼저 막는다(403). 토큰이 있어도 로그인이 필요하다(401).
        // 이때 세션(쿠키)이 생기지 않는지는 SessionCookieTest 가 실제 톰캣으로 확인한다. 테스트 도구 csrf() 는
        // 한 번 쓰이면 같은 컨텍스트의 토큰 저장소를 테스트용(세션에 저장)으로 바꿔 끼우기 때문이다.
        mvc.perform(delete("/api/v1/me").with(from("198.51.100.43")))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/me").with(csrf()).with(from("198.51.100.43")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 회원_줄이_없어도_탈퇴는_204다() throws Exception {
        // 다른 기기에서 이미 탈퇴했거나 회원 행을 만들기 전. 결과는 같다(데이터 없음)
        mvc.perform(delete("/api/v1/me").session(new MockHttpSession()).with(kakaoUser("9000000003")).with(csrf())
                        .with(from("198.51.100.44")))
                .andExpect(status().isNoContent());
    }
}
