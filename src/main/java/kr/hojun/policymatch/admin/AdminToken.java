package kr.hojun.policymatch.admin;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 관리용 토큰(ADMIN_TOKEN). 스크립트 · curl 이 X-Admin-Token 헤더에 실어 보내면,
 * AdminTokenFilter 가 이 값과 맞춰 보고 그 요청 한 번에만 ADMIN 역할을 준다.
 *
 * 비교는 MessageDigest.isEqual 로 한다. String.equals 는 앞 글자부터 다르면 바로 끝나서
 * 응답 시간 차이로 토큰을 한 글자씩 알아내는 타이밍 공격의 단서가 될 수 있다.
 *
 * 배경: docs/decisions.md D-020 · D-036
 */
@Component
public class AdminToken {

    private final byte[] token;

    public AdminToken(@Value("${admin.token:}") String token) {
        this.token = token == null ? new byte[0] : token.getBytes(StandardCharsets.UTF_8);
    }

    /** 서버에 토큰이 설정돼 있는지. 비어 있으면 헤더로는 아무도 관리자가 될 수 없다(필터가 503). */
    public boolean configured() {
        return token.length > 0;
    }

    /** 헤더 값이 설정된 토큰과 같은지. 서버에 토큰이 없거나 헤더가 없으면 false. */
    public boolean matches(String given) {
        if (token.length == 0 || given == null) {
            return false;
        }
        return MessageDigest.isEqual(token, given.getBytes(StandardCharsets.UTF_8));
    }
}
