package kr.hojun.policymatch.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * 카카오 '연결 끊기'(회원 탈퇴 시). POST https://kapi.kakao.com/v1/user/unlink
 *
 * 사용자 토큰 대신 앱의 어드민 키(Authorization: KakaoAK …)로 부른다. 로그인 때 받은 토큰은 바로 버렸기 때문이다
 * (DiscardingAuthorizedClientRepository). 어드민 키는 서버의 .env 에만 두고, 카카오 콘솔에서 연결 끊기 용도로만 허용한다.
 * 연결을 끊으면 카카오 쪽 동의도 사라져, 다시 로그인하면 처음처럼 동의 화면이 나온다.
 *
 * 배경: docs/decisions.md D-031
 */
@Component
public class KakaoUnlinkClient {

    private final String adminKey;
    private final String url;
    private final RestClient restClient;

    public KakaoUnlinkClient(@Value("${kakao.login.admin-key:}") String adminKey,
                             @Value("${kakao.login.unlink-url:https://kapi.kakao.com/v1/user/unlink}") String url) {
        this.adminKey = adminKey == null ? "" : adminKey.strip();
        this.url = url;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3_000);
        factory.setReadTimeout(5_000);
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /**
     * 연결을 끊는다. 어드민 키가 없으면 호출하지 않고 false 를 돌려준다.
     * 카카오 응답이 2xx 가 아니면 RestClientException 을 던진다.
     *
     * @param memberNo 카카오 회원번호
     */
    public boolean unlink(String memberNo) {
        if (adminKey.isEmpty()) {
            return false;
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("target_id_type", "user_id");
        form.add("target_id", memberNo);
        restClient.post()
                .uri(url)
                .header(HttpHeaders.AUTHORIZATION, "KakaoAK " + adminKey)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .toBodilessEntity();
        return true;
    }
}
