package kr.hojun.policymatch.member;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * 지금 요청한 사람의 회원 id 를 찾는다.
 *
 * 세션에는 (로그인 제공자, 회원번호)만 있으므로 요청마다 회원 테이블에서 id 를 찾는다(유니크 키 조회 1번).
 * 회원 행이 없으면 다른 기기에서 탈퇴한 것이므로 이 세션도 끊고 401 을 준다.
 * 세션이 앱 메모리에 있어 탈퇴 순간 다른 기기의 세션까지 지울 수는 없으므로, 다음 요청 때 끊는 방식이다
 * (그 전까지 그 세션에는 회원번호만 남고 DB 데이터는 없다).
 *
 * 배경: docs/decisions.md D-031
 */
@Component
public class CurrentMember {

    private final MemberStore members;

    public CurrentMember(MemberStore members) {
        this.members = members;
    }

    public long require(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof OAuth2AuthenticationToken token)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
        }
        Optional<Long> id = members.find(token.getAuthorizedClientRegistrationId(), token.getName());
        if (id.isEmpty()) {
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            SecurityContextHolder.clearContext();
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "회원 정보가 없습니다. 다시 로그인해 주세요.");
        }
        return id.get();
    }
}
