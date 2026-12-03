package kr.hojun.policymatch.subscribe;

import java.util.List;
import java.util.Optional;
import kr.hojun.policymatch.match.MatchRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * subscription 표 담당 (D-032, V14). 시각은 모두 DB 의 NOW() 로 정한다(DB 시간대 = 한국 시간) —
 * 앱과 DB 의 시계가 조금 달라도 '보낸 시각'과 '만료 시각'이 같은 시계에서 나온다.
 */
@Repository
public class SubscriptionStore {

    public static final String PENDING = "PENDING";
    public static final String ACTIVE = "ACTIVE";

    /** 확인 링크 유효 시간. 화면 · 메일 · 처리방침의 "24시간"과 같은 값이어야 한다 */
    public static final int CONFIRM_HOURS = 24;

    /** 같은 주소로 확인 메일을 다시 보내기까지 기다리는 시간(분) */
    public static final int RESEND_MINUTES = 10;

    private final JdbcTemplate jdbc;

    public SubscriptionStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 이 주소로 최근 RESEND_MINUTES 분 안에 확인 메일을 보냈는가 (아직 확인하지 않은 신청 기준) */
    public boolean sentRecently(String email) {
        Integer n = jdbc.queryForObject("""
                SELECT COUNT(*) FROM subscription
                WHERE email = ? AND status = 'PENDING'
                  AND confirm_sent_at > NOW() - INTERVAL %d MINUTE
                """.formatted(RESEND_MINUTES), Integer.class, email);
        return n != null && n > 0;
    }

    /** 오늘(한국 날짜) 확인 메일을 보낸 수. 하루 상한 확인용 */
    public int countSentToday() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM subscription WHERE confirm_sent_at >= CURDATE()",
                Integer.class);
        return n == null ? 0 : n;
    }

    /**
     * 확인 전 신청을 저장한다. 이 주소의 PENDING 줄이 이미 있으면 그 줄의 조건 · 토큰을 바꾼다(이전 링크는 더 이상 맞지 않는다).
     * ACTIVE 줄은 건드리지 않는다 — 새 조건은 링크를 누를 때 ACTIVE 를 바꾼다.
     */
    public void savePending(String email, MatchRequest conditions, String tokenHash) {
        jdbc.update("""
                INSERT INTO subscription
                    (email, status, age, sido, income, job, confirm_token_hash, confirm_expires_at, confirm_sent_at)
                VALUES (?, 'PENDING', ?, ?, ?, ?, ?, NOW() + INTERVAL %d HOUR, NOW()) AS req
                ON DUPLICATE KEY UPDATE
                    age                = req.age,
                    sido               = req.sido,
                    income             = req.income,
                    job                = req.job,
                    confirm_token_hash = req.confirm_token_hash,
                    confirm_expires_at = req.confirm_expires_at,
                    confirm_sent_at    = req.confirm_sent_at
                """.formatted(CONFIRM_HOURS),
                email, conditions.age(), conditions.sido(), conditions.income(), conditions.job(), tokenHash);
    }

    /** 확인 메일을 보내지 못했을 때 방금 저장한 신청을 지운다 */
    public void deletePending(String email) {
        jdbc.update("DELETE FROM subscription WHERE email = ? AND status = 'PENDING'", email);
    }

    /**
     * 토큰 해시로 확인 전 신청 한 줄을 찾고, 같은 링크를 동시에 두 번 눌러도 한 번만 처리되게 잠근다(FOR UPDATE).
     * 반드시 트랜잭션 안에서 부른다.
     */
    public Optional<PendingRow> lockPending(String tokenHash) {
        List<PendingRow> rows = jdbc.query("""
                SELECT id, email, confirm_expires_at < NOW() AS expired
                FROM subscription
                WHERE status = 'PENDING' AND confirm_token_hash = ?
                FOR UPDATE
                """,
                (rs, i) -> new PendingRow(rs.getLong("id"), rs.getString("email"), rs.getBoolean("expired")),
                tokenHash);
        return rows.stream().findFirst();
    }

    /**
     * 확인 끝: 이 주소의 이전 ACTIVE 줄(옛 조건)을 지우고, 이 줄을 ACTIVE 로 바꾼다.
     * 확인 토큰은 지우고(한 번만 쓰는 링크), 수신거부 토큰을 새로 넣는다. 반드시 lockPending 과 같은 트랜잭션에서 부른다.
     */
    public void activate(PendingRow row, String unsubscribeToken) {
        jdbc.update("DELETE FROM subscription WHERE email = ? AND status = 'ACTIVE'", row.email());
        jdbc.update("""
                UPDATE subscription
                SET status = 'ACTIVE', confirm_token_hash = NULL, confirm_expires_at = NULL,
                    confirmed_at = NOW(), unsubscribe_token = ?
                WHERE id = ?
                """, unsubscribeToken, row.id());
    }

    public void deleteById(long id) {
        jdbc.update("DELETE FROM subscription WHERE id = ?", id);
    }

    /** @param expired 확인 링크가 만료됐는가 (DB 시각 기준) */
    public record PendingRow(long id, String email, boolean expired) {}
}
