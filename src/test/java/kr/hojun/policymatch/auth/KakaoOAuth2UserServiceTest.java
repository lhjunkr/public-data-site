package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import kr.hojun.policymatch.admin.AdminMembers;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;

/** 카카오 사용자 정보에서 회원번호만 남기는지 확인한다. 카카오를 호출하는 부분은 가짜로 바꾼다. (D-031) */
class KakaoOAuth2UserServiceTest {

    /** 카카오가 돌려준 것처럼 만든 사용자. nameKey 는 응답에 있는 필드여야 한다. */
    private static KakaoOAuth2UserService kakaoReturning(Map<String, Object> attributes, String nameKey) {
        OAuth2User fromKakao = new DefaultOAuth2User(
                List.of(new SimpleGrantedAuthority("OAUTH2_USER")), attributes, nameKey);
        return new KakaoOAuth2UserService(request -> fromKakao);
    }

    @Test
    void 회원번호만_남기고_닉네임_이메일_같은_나머지는_버린다() {
        Map<String, Object> response = Map.of(
                "id", 4321098765L,
                "connected_at", "2026-12-24T01:02:03Z",
                "properties", Map.of("nickname", "홍길동"),
                "kakao_account", Map.of("email", "someone@example.com"));

        OAuth2User user = kakaoReturning(response, "id").loadUser(null);

        assertEquals(Map.of("id", "4321098765"), user.getAttributes());
        assertEquals("4321098765", user.getName());
        // 권한 안에도 응답 사본이 남지 않는다(기본 구현은 OAuth2UserAuthority 안에 응답 전체를 복사한다)
        assertEquals(List.of("ROLE_USER"),
                user.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList());
    }

    @Test
    void 관리자_목록에_있는_회원번호만_ADMIN_역할을_받는다() {
        AdminMembers admins = new AdminMembers("4321098765");
        OAuth2User admin = new KakaoOAuth2UserService(
                request -> new DefaultOAuth2User(List.of(new SimpleGrantedAuthority("OAUTH2_USER")),
                        Map.of("id", 4321098765L), "id"), admins).loadUser(null);
        OAuth2User member = new KakaoOAuth2UserService(
                request -> new DefaultOAuth2User(List.of(new SimpleGrantedAuthority("OAUTH2_USER")),
                        Map.of("id", 1111111111L), "id"), admins).loadUser(null);

        // DefaultOAuth2User 는 권한을 이름순으로 정렬해 둔다(ROLE_ADMIN 이 ROLE_USER 앞). 순서가 아니라 들어 있는지를 본다
        assertEquals(Set.of("ROLE_USER", "ROLE_ADMIN"),
                admin.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet()));
        assertEquals(Set.of("ROLE_USER"),
                member.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet()));
    }

    @Test
    void 회원번호가_없거나_숫자가_아니면_로그인을_막는다() {
        assertThrows(OAuth2AuthenticationException.class,
                () -> kakaoReturning(Map.of("connected_at", "2026-12-24T01:02:03Z"), "connected_at").loadUser(null));
        for (Object bad : new Object[] {"", "abc", "0", -1L, "12a"}) {
            assertThrows(OAuth2AuthenticationException.class,
                    () -> kakaoReturning(Map.of("id", bad), "id").loadUser(null), "id=" + bad);
        }
    }
}
