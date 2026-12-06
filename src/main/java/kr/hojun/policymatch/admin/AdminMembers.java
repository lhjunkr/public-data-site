package kr.hojun.policymatch.admin;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 관리자 화면에 들어갈 수 있는 카카오 회원번호 목록(admin.kakao-member-nos, 쉼표로 구분).
 *
 * 카카오 로그인이 끝날 때 회원번호가 이 목록에 있으면 ROLE_ADMIN 을 함께 준다(KakaoOAuth2UserService).
 * 목록을 DB 가 아니라 서버 설정(.env)에 두는 이유: 관리자는 한 명이고 바뀔 일이 드물다. DB 에 두면 '관리자를 지정하는 화면'이
 * 또 필요하고, 그 화면을 누가 열 수 있는지가 다시 문제가 된다. 설정을 바꾸려면 서버에 들어가야 하므로 그 자체가 잠금이다.
 *
 * 목록에 회원번호가 아닌 값이 있으면 앱을 띄우지 않는다. 오타로 관리자가 조용히 0명이 되는 것보다 배포가 멈추는 편이 바로 보인다(D-020).
 * 로그에는 개수만 남기고 번호는 남기지 않는다.
 *
 * 배경: docs/decisions.md D-036
 */
@Component
public class AdminMembers {

    private static final Logger log = LoggerFactory.getLogger(AdminMembers.class);

    /** 카카오 회원번호 모양(KakaoOAuth2UserService 와 같은 규칙): 0 으로 시작하지 않는 1~19자리 숫자. */
    private static final Pattern MEMBER_NO = Pattern.compile("[1-9][0-9]{0,18}");

    private final Set<String> memberNos;

    @Autowired
    public AdminMembers(@Value("${admin.kakao-member-nos:}") String raw) {
        this(parse(raw));
        log.info("관리자 카카오 회원번호 {}개 설정됨", memberNos.size());
    }

    private AdminMembers(Set<String> memberNos) {
        this.memberNos = memberNos;
    }

    /** 관리자가 없는 목록. 테스트와 기본 생성자가 쓴다. */
    public static AdminMembers none() {
        return new AdminMembers(Set.of());
    }

    static Set<String> parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        Set<String> nos = new LinkedHashSet<>();
        for (String part : raw.split(",")) {
            String no = part.trim();
            if (no.isEmpty()) {
                continue;
            }
            if (!MEMBER_NO.matcher(no).matches()) {
                throw new IllegalStateException(
                        "admin.kakao-member-nos(ADMIN_KAKAO_MEMBER_NOS)에 카카오 회원번호가 아닌 값이 있습니다. 숫자만 쉼표로 구분해 적으십시오.");
            }
            nos.add(no);
        }
        return Set.copyOf(nos);
    }

    public boolean contains(String memberNo) {
        return memberNo != null && memberNos.contains(memberNo);
    }

    public int count() {
        return memberNos.size();
    }
}
