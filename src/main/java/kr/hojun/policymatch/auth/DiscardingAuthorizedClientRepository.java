package kr.hojun.policymatch.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;

/**
 * 카카오 토큰(액세스 · 리프레시)을 어디에도 저장하지 않는다 (D-031).
 *
 * 스프링 기본값은 로그인한 사람마다 카카오 토큰을 앱 메모리(InMemoryOAuth2AuthorizedClientService)에 계속 쌓아 둔다.
 * 우리는 로그인할 때 회원번호를 한 번 받은 뒤 카카오 API 를 다시 부르지 않으므로 토큰이 필요 없다.
 * 쓰지 않는 열쇠를 들고 있지 않으면, 서버가 뚫려도 이용자의 카카오 계정 쪽으로 넘어갈 수단이 없다.
 * 탈퇴할 때의 '연결 끊기'는 사용자 토큰 대신 앱의 어드민 키로 부른다(12/25).
 */
public class DiscardingAuthorizedClientRepository implements OAuth2AuthorizedClientRepository {

    @Override
    public <T extends OAuth2AuthorizedClient> T loadAuthorizedClient(String clientRegistrationId,
                                                                     Authentication principal,
                                                                     HttpServletRequest request) {
        return null;
    }

    @Override
    public void saveAuthorizedClient(OAuth2AuthorizedClient authorizedClient, Authentication principal,
                                     HttpServletRequest request, HttpServletResponse response) {
        // 저장하지 않는다
    }

    @Override
    public void removeAuthorizedClient(String clientRegistrationId, Authentication principal,
                                       HttpServletRequest request, HttpServletResponse response) {
        // 저장한 것이 없다
    }
}
