package kr.hojun.policymatch.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;

/** 카카오 로그인 설정 검증. (D-031) */
class KakaoLoginTest {

    @Test
    void 키가_둘_다_없으면_로그인만_꺼진다() {
        assertFalse(new KakaoLogin("", "", 720).enabled());
        assertFalse(new KakaoLogin(null, "  ", 720).enabled());
    }

    @Test
    void 키가_하나만_있으면_앱이_뜨지_않는다() {
        assertThrows(IllegalStateException.class, () -> new KakaoLogin("client", "", 720));
        assertThrows(IllegalStateException.class, () -> new KakaoLogin("", "secret", 720));
    }

    @Test
    void 카카오_등록_정보는_본문으로_인증하고_동의항목을_요청하지_않는다() {
        KakaoLogin kakao = new KakaoLogin(" client ", "secret", 720);
        ClientRegistration r = kakao.registration();

        assertTrue(kakao.enabled());
        assertEquals("client", r.getClientId());
        assertEquals(ClientAuthenticationMethod.CLIENT_SECRET_POST, r.getClientAuthenticationMethod());
        assertEquals(AuthorizationGrantType.AUTHORIZATION_CODE, r.getAuthorizationGrantType());
        assertTrue(r.getScopes().isEmpty(), "scope 를 요청하면 카카오 동의 화면에 개인정보 항목이 생긴다");
        assertEquals("{baseUrl}/login/oauth2/code/{registrationId}", r.getRedirectUri());
        assertEquals("https://kauth.kakao.com/oauth/authorize", r.getProviderDetails().getAuthorizationUri());
        assertEquals("https://kauth.kakao.com/oauth/token", r.getProviderDetails().getTokenUri());
        assertEquals("https://kapi.kakao.com/v2/user/me", r.getProviderDetails().getUserInfoEndpoint().getUri());
        assertEquals("id", r.getProviderDetails().getUserInfoEndpoint().getUserNameAttributeName());
    }

    @Test
    void 로그인_뒤_유지_시간은_분을_초로_바꿔_쓴다() {
        assertEquals(12 * 60 * 60, new KakaoLogin("a", "b", 720).sessionIdleSeconds());
        assertThrows(IllegalStateException.class, () -> new KakaoLogin("a", "b", 0));
    }
}
