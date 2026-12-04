package kr.hojun.policymatch.member;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 회원 테이블(member). 회원 = (로그인 제공자, 제공자의 회원번호) 한 쌍뿐이다.
 *
 * 회원 행은 로그인에 성공할 때 만든다(LoginSuccessHandler). 로그인이 필요한 API 는 요청마다 이 행이 있는지 확인한다.
 * 다른 기기에서 탈퇴했으면 행이 없으므로 그 세션도 끊는다(CurrentMember).
 *
 * 배경: docs/decisions.md D-031
 */
@Repository
public class MemberStore {

    private final JdbcTemplate jdbc;

    public MemberStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 회원 id 를 돌려준다. 없으면 만든다. 같은 사람이 동시에 두 번 로그인해도 유니크 키 덕분에 한 행만 생긴다. */
    public long ensure(String provider, String providerUserId) {
        jdbc.update("""
                INSERT INTO member (provider, provider_user_id) VALUES (?, ?)
                ON DUPLICATE KEY UPDATE id = id
                """, provider, providerUserId);
        return find(provider, providerUserId)
                .orElseThrow(() -> new IllegalStateException("회원 줄을 만들지 못했습니다."));
    }

    public Optional<Long> find(String provider, String providerUserId) {
        List<Long> ids = jdbc.queryForList(
                "SELECT id FROM member WHERE provider = ? AND provider_user_id = ?",
                Long.class, provider, providerUserId);
        return ids.stream().findFirst();
    }

    /** 회원을 지우고 지운 행 수(0 또는 1)를 돌려준다. 즐겨찾기는 외래 키의 ON DELETE CASCADE 로 함께 지워진다. */
    public int delete(long memberId) {
        return jdbc.update("DELETE FROM member WHERE id = ?", memberId);
    }
}
