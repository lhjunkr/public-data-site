package kr.hojun.policymatch.auth;

import java.util.List;
import java.util.Map;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;

/**
 * 카카오 사용자 정보 응답에서 회원번호(id) 하나만 남긴다.
 *
 * 카카오는 동의항목이 켜져 있으면 닉네임 · 프로필 사진 같은 값도 함께 보낸다. 콘솔에서 모두 '사용 안 함'으로 두었지만,
 * 나중에 누군가 콘솔에서 켜더라도 서버에 남지 않도록 코드에서 한 번 더 버린다.
 * 기본 구현(DefaultOAuth2UserService)은 응답 전체를 사용자 속성과 권한(OAuth2UserAuthority)에 복사해 두므로 둘 다 새로 만든다.
 *
 * 배경: docs/decisions.md D-031
 */
public class KakaoOAuth2UserService implements OAuth2UserService<OAuth2UserRequest, OAuth2User> {

    /** 카카오 회원번호의 속성 이름. 회원번호는 카카오가 앱마다 다르게 발급하는 사용자 번호다. */
    public static final String MEMBER_NO = "id";

    private final OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate;

    public KakaoOAuth2UserService() {
        this(new DefaultOAuth2UserService());
    }

    /** 테스트용: 카카오를 호출하는 부분을 가짜로 바꿔 넣는다. */
    KakaoOAuth2UserService(OAuth2UserService<OAuth2UserRequest, OAuth2User> delegate) {
        this.delegate = delegate;
    }

    @Override
    public OAuth2User loadUser(OAuth2UserRequest request) throws OAuth2AuthenticationException {
        return onlyMemberNo(delegate.loadUser(request));
    }

    static OAuth2User onlyMemberNo(OAuth2User kakaoUser) {
        Object raw = kakaoUser.getAttributes().get(MEMBER_NO);
        String memberNo = raw == null ? "" : String.valueOf(raw);
        if (!memberNo.matches("[1-9][0-9]{0,18}")) {
            throw new OAuth2AuthenticationException(new OAuth2Error("invalid_user_info_response",
                    "카카오 사용자 정보에 회원번호가 없습니다.", null));
        }
        return new DefaultOAuth2User(
                List.of(new SimpleGrantedAuthority("ROLE_USER")),
                Map.<String, Object>of(MEMBER_NO, memberNo),
                MEMBER_NO);
    }
}
