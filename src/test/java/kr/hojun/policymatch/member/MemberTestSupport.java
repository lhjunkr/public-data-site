package kr.hojun.policymatch.member;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oauth2Login;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** 회원 · 즐겨찾기 테스트가 함께 쓰는 준비물. */
final class MemberTestSupport {

    /** 테스트용 카카오 등록 정보. 실제 카카오로는 요청이 가지 않는다. */
    static final ClientRegistration KAKAO = ClientRegistration.withRegistrationId("kakao")
            .clientId("test-kakao-client")
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
            .authorizationUri("https://kauth.kakao.com/oauth/authorize")
            .tokenUri("https://kauth.kakao.com/oauth/token")
            .build();

    private MemberTestSupport() {
    }

    /** 카카오 회원번호 memberNo 로 로그인한 상태(KakaoOAuth2UserService 가 만드는 것과 같은 형식). */
    static RequestPostProcessor kakaoUser(String memberNo) {
        return oauth2Login()
                .clientRegistration(KAKAO)
                .oauth2User(new DefaultOAuth2User(List.of(new SimpleGrantedAuthority("ROLE_USER")),
                        Map.<String, Object>of("id", memberNo), "id"));
    }

    /** 요청 제한이 다른 테스트와 섞이지 않게 테스트마다 다른 IP 를 쓴다. */
    static RequestPostProcessor from(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }

    /** 시험용 정책 한 건과 칩(housing.rent)을 넣고, 만든 정책의 id 를 돌려준다. */
    static long insertPolicy(JdbcTemplate jdbc, String policyNo, String title, String endDate) {
        jdbc.update("""
                INSERT INTO policy (policy_no, title, age_limit_yn, min_age, max_age,
                                    earn_cnd_se_cd, earn_max_amt, view_count,
                                    apply_start_date, apply_end_date)
                VALUES (?, ?, 'N', 19, 39, '0043002', 5000, 0, '2026-01-01', ?)
                """, policyNo, title, endDate);
        long id = jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = ?", Long.class, policyNo);
        jdbc.update("INSERT INTO policy_category (policy_id, category_code) VALUES (?, 'housing.rent')", id);
        return id;
    }

    static int count(JdbcTemplate jdbc, String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n == null ? 0 : n;
    }
}
