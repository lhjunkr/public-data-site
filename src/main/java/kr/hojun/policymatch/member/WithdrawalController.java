package kr.hojun.policymatch.member;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 회원 탈퇴 API(DELETE /api/v1/me). 로그인 + X-CSRF-TOKEN 이 있어야 한다(SecurityConfig).
 * 처리 순서: 회원 데이터 삭제 · 카카오 연결 끊기(WithdrawalService) → 세션 · 쿠키 삭제 → 204.
 * 화면은 204 를 받으면 이 브라우저의 즐겨찾기 사본도 지운다.
 *
 * 배경: docs/decisions.md D-031
 */
@RestController
public class WithdrawalController {

    private final WithdrawalService service;

    public WithdrawalController(WithdrawalService service) {
        this.service = service;
    }

    @DeleteMapping("/api/v1/me")
    public ResponseEntity<Void> withdraw(HttpServletRequest request, HttpServletResponse response) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof OAuth2AuthenticationToken token)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
        }
        service.withdraw(token.getAuthorizedClientRegistrationId(), token.getName());

        // 로그아웃과 같은 처리: 세션 삭제 + 인증 정보 비우기 + 세션 쿠키 삭제
        new SecurityContextLogoutHandler().logout(request, response, auth);
        new CookieClearingLogoutHandler("JSESSIONID").logout(request, response, auth);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
