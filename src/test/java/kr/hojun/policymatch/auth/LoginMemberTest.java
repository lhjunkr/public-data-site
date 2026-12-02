package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import kr.hojun.policymatch.member.MemberStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.transaction.annotation.Transactional;

/** 카카오 로그인에 성공하면 회원 줄이 생기고(두 번 로그인해도 하나), 세션 유지 시간이 늘어난다 (12/25) */
@SpringBootTest
@Transactional
class LoginMemberTest {

    @Autowired MemberStore members;
    @Autowired JdbcTemplate jdbc;

    @Test
    void 로그인하면_회원_줄을_한_번만_만들고_세션을_12시간으로_늘리고_첫_화면으로_보낸다() throws Exception {
        DefaultOAuth2User user = new DefaultOAuth2User(List.of(new SimpleGrantedAuthority("ROLE_USER")),
                Map.<String, Object>of("id", "9000000010"), "id");
        OAuth2AuthenticationToken token = new OAuth2AuthenticationToken(user, user.getAuthorities(), "kakao");
        LoginSuccessHandler handler = new LoginSuccessHandler(12 * 60 * 60, members);

        for (int i = 0; i < 2; i++) {
            MockHttpServletRequest request = new MockHttpServletRequest();
            MockHttpSession session = new MockHttpSession();
            request.setSession(session);
            MockHttpServletResponse response = new MockHttpServletResponse();

            handler.onAuthenticationSuccess(request, response, token);

            assertEquals(12 * 60 * 60, session.getMaxInactiveInterval());
            assertEquals("/", response.getRedirectedUrl());
        }
        Integer rows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM member WHERE provider = 'kakao' AND provider_user_id = '9000000010'", Integer.class);
        assertEquals(1, rows);
    }
}
