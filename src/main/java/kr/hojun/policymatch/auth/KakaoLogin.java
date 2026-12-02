package kr.hojun.policymatch.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.stereotype.Component;

/**
 * 카카오 로그인 설정 (D-031, 12/24).
 *
 * client-id 는 Kakao Developers 의 [앱] > [플랫폼 키] > [REST API 키] 값, client-secret 은 그 키의 클라이언트 시크릿이다.
 *  - 둘 다 비어 있으면 로그인 기능만 끈다. 사이트는 그대로 동작하고 화면은 로그인 버튼을 숨긴다(로그인은 선택 기능).
 *  - 하나만 있으면 설정 실수이므로 앱이 뜨지 않게 한다(D-020: 틀린 설정은 배포 직후 헬스체크에서 드러나게).
 *
 * 등록 정보를 application.properties 의 spring.security.oauth2.client.* 대신 코드로 만드는 이유:
 * 스프링 부트 자동 설정은 client-id 가 비어 있으면 앱을 띄우지 않는다. "키가 없으면 로그인만 끄기"를 하려면 직접 만들어야 한다.
 */
@Component
public class KakaoLogin {

    public static final String REGISTRATION_ID = "kakao";

    private final String clientId;
    private final String clientSecret;
    private final int sessionIdleMinutes;

    public KakaoLogin(@Value("${kakao.login.client-id:}") String clientId,
                      @Value("${kakao.login.client-secret:}") String clientSecret,
                      @Value("${kakao.login.session-idle-minutes:720}") int sessionIdleMinutes) {
        this.clientId = clientId == null ? "" : clientId.strip();
        this.clientSecret = clientSecret == null ? "" : clientSecret.strip();
        this.sessionIdleMinutes = sessionIdleMinutes;
        if (this.clientId.isEmpty() != this.clientSecret.isEmpty()) {
            throw new IllegalStateException("카카오 로그인 설정이 반쪽입니다: "
                    + "KAKAO_CLIENT_ID 와 KAKAO_CLIENT_SECRET 은 둘 다 넣거나 둘 다 비워야 합니다.");
        }
        if (sessionIdleMinutes < 1) {
            throw new IllegalStateException("kakao.login.session-idle-minutes 는 1 이상이어야 합니다.");
        }
    }

    /** 키가 있어 로그인을 켤 수 있는가 */
    public boolean enabled() {
        return !clientId.isEmpty();
    }

    /** 로그인을 마친 세션이 아무 요청 없이 유지되는 시간(초) */
    int sessionIdleSeconds() {
        return sessionIdleMinutes * 60;
    }

    ClientRegistration registration() {
        return ClientRegistration.withRegistrationId(REGISTRATION_ID)
                .clientName("Kakao")
                .clientId(clientId)
                .clientSecret(clientSecret)
                // 카카오 토큰 요청은 client_id · client_secret 을 본문(form)에 담는다 (Authorization: Basic 헤더가 아님)
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                // {baseUrl} 은 요청에서 만든다. Caddy 뒤에서는 X-Forwarded-Proto: https 덕분에 https://chajaga.com 이 된다(D-025)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .authorizationUri("https://kauth.kakao.com/oauth/authorize")
                .tokenUri("https://kauth.kakao.com/oauth/token")
                .userInfoUri("https://kapi.kakao.com/v2/user/me")
                // 사용자 정보 응답의 id(회원번호)가 이 사용자의 이름(Authentication.getName())이 된다
                .userNameAttributeName(KakaoOAuth2UserService.MEMBER_NO)
                // scope 는 요청하지 않는다: 닉네임 · 프로필 사진 · 이메일 같은 동의항목을 받지 않는다(D-031)
                .build();
    }
}
