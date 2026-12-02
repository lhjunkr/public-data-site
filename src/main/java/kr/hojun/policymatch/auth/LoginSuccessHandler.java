package kr.hojun.policymatch.auth;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;

/**
 * 카카오 로그인이 끝나면 세션 유지 시간을 늘리고 첫 화면("/")으로 보낸다 (D-031).
 *
 * 세션 기본 유지 시간(server.servlet.session.timeout=10m)은 '로그인하는 중'인 세션 몫이다.
 * 로그인 버튼만 누르고 떠난 세션이 메모리에 오래 남지 않게 짧게 두고, 로그인을 마친 세션만 길게(기본 12시간) 늘린다.
 *
 * 돌아갈 곳은 항상 "/" 하나다. 요청이 돌아갈 주소를 정하게 하면 남의 사이트로 보내는 열린 리다이렉트가 된다.
 * 로그인 전에 보던 검색 조건(# 뒤)은 화면이 sessionStorage 에 적어 두었다가 되살린다(index.html).
 *
 * 세션 번호는 이 처리 전에 스프링 시큐리티가 새로 바꾼다(세션 고정 공격 방지, 기본 동작). 여기서 따로 하지 않는다.
 */
public class LoginSuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    private final int idleSeconds;

    public LoginSuccessHandler(int idleSeconds) {
        super("/");
        setAlwaysUseDefaultTargetUrl(true);
        this.idleSeconds = idleSeconds;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException, ServletException {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.setMaxInactiveInterval(idleSeconds);
        }
        super.onAuthenticationSuccess(request, response, authentication);
    }
}
