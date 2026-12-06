package kr.hojun.policymatch.subscribe;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import kr.hojun.policymatch.match.MatchRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * subscription 테이블을 관리한다. 시각은 모두 DB 의 NOW() 로 정한다(DB 시간대 = 한국 시간).
 * 앱과 DB 의 시계가 조금 달라도 '보낸 시각'과 '만료 시각'이 같은 시계에서 나오게 하기 위해서다.
 *
 * 배경: docs/decisions.md D-032
 */
@Repository
public class SubscriptionStore {

    public static final String PENDING = "PENDING";
    public static final String ACTIVE = "ACTIVE";

    /** 확인 링크 유효 시간. 화면 · 메일 · 개인정보 처리방침의 "24시간"과 같은 값이어야 한다. */
    public static final int CONFIRM_HOURS = 24;

    /** 같은 주소로 확인 메일을 다시 보내기까지 기다리는 시간(분). */
    public static final int RESEND_MINUTES = 10;

    private final JdbcTemplate jdbc;

    public SubscriptionStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 이 주소로 최근 RESEND_MINUTES 분 안에 확인 메일을 보냈는지(아직 확인하지 않은 신청 기준). */
    public boolean sentRecently(String email) {
        Integer n = jdbc.queryForObject("""
                SELECT COUNT(*) FROM subscription
                WHERE email = ? AND status = 'PENDING'
                  AND confirm_sent_at > NOW() - INTERVAL %d MINUTE
                """.formatted(RESEND_MINUTES), Integer.class, email);
        return n != null && n > 0;
    }

    /** 오늘(한국 날짜) 보낸 확인 메일 수. 하루 상한 확인용. */
    public int countSentToday() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM subscription WHERE confirm_sent_at >= CURDATE()",
                Integer.class);
        return n == null ? 0 : n;
    }

    /**
     * 확인 전 신청을 저장한다. 이 주소의 PENDING 행이 이미 있으면 그 행의 조건 · 토큰을 바꾼다(이전 링크는 더 이상 쓸 수 없다).
     * ACTIVE 행은 건드리지 않는다. 새 조건은 확인 링크를 누를 때 ACTIVE 에 반영된다.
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

    /** 확인 메일을 보내지 못했을 때 방금 저장한 신청을 지운다. */
    public void deletePending(String email) {
        jdbc.update("DELETE FROM subscription WHERE email = ? AND status = 'PENDING'", email);
    }

    /**
     * 토큰 해시로 확인 전 신청 한 행을 찾고, 같은 링크를 동시에 두 번 눌러도 한 번만 처리되게 잠근다(FOR UPDATE).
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
     * 확인 완료: 이 주소의 이전 ACTIVE 행(옛 조건)을 지우고, 이 행을 ACTIVE 로 바꾼다.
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

    // ---- 주간 요약 · 수신거부 · 미확인 신청 파기 ---------------------------------------------------

    /** 주간 요약 간격(일). 이 기간이 지나야 다음 요약 차례가 된다. */
    public static final int DIGEST_DAYS = 7;

    /**
     * 주간 요약 차례가 된 구독: ACTIVE 이고, 한 번도 처리하지 않았거나 마지막 처리 후 7일이 지난 것.
     * 오래 기다린 행부터(처음이면 확인 시각 기준) 최대 limit 행.
     * since = '새 정책'을 세기 시작할 시각: 마지막 처리 시각, 처음이면 지금부터 7일 전.
     *
     * @param force true 면 7일 조건을 무시한다(관리용 '지금 보내기' 시험)
     */
    public List<DueSubscription> findDue(int limit, boolean force) {
        return jdbc.query("""
                SELECT id, email, age, sido, income, job, unsubscribe_token,
                       COALESCE(last_digest_at, NOW() - INTERVAL %d DAY) AS since
                FROM subscription
                WHERE status = 'ACTIVE'
                  AND (? OR last_digest_at IS NULL OR last_digest_at <= NOW() - INTERVAL %d DAY)
                ORDER BY COALESCE(last_digest_at, confirmed_at), id
                LIMIT ?
                """.formatted(DIGEST_DAYS, DIGEST_DAYS),
                (rs, i) -> new DueSubscription(
                        rs.getLong("id"), rs.getString("email"), rs.getInt("age"), rs.getString("sido"),
                        (Long) rs.getObject("income", Long.class), rs.getString("job"),
                        rs.getString("unsubscribe_token"), rs.getTimestamp("since").toLocalDateTime()),
                force, limit);
    }

    /** 이 구독의 주간 요약을 처리했다고 표시한다(보냈거나 보낼 정책이 없었음). 다음 차례는 7일 뒤. */
    public void markDigested(long id) {
        jdbc.update("UPDATE subscription SET last_digest_at = NOW() WHERE id = ? AND status = 'ACTIVE'", id);
    }

    /**
     * since 이후 DB 에 처음 들어온 활성 정책 id. policy.created_at 은 매일 갱신(UPSERT)이 바꾸지 않는다.
     * 숨긴 정책은 뺀다(D-036). 메일 본문은 매칭 결과에서 고르므로 어차피 빠지지만, '새 정책' 판단에서도 같은 기준을 쓴다.
     */
    public Set<Long> policiesCreatedSince(LocalDateTime since) {
        return new HashSet<>(jdbc.queryForList(
                "SELECT id FROM policy WHERE active = TRUE AND hidden = FALSE AND created_at > ?", Long.class,
                Timestamp.valueOf(since)));
    }

    /**
     * 수신거부: 이 토큰의 주소에 해당하는 행을 모두 지운다(구독 · 확인 전 신청 모두). 지운 행 수를 돌려주고, 토큰이 없으면 0.
     * 반드시 트랜잭션 안에서 부른다. 주소를 읽고(잠금) 지우는 두 문장이 한 묶음이어야 하기 때문이다.
     * (MySQL 은 DELETE 의 서브쿼리에서 같은 테이블을 읽을 수 없어 한 문장으로 쓰지 않는다.)
     */
    public int unsubscribe(String unsubscribeToken) {
        List<String> emails = jdbc.queryForList(
                "SELECT email FROM subscription WHERE unsubscribe_token = ? FOR UPDATE", String.class, unsubscribeToken);
        if (emails.isEmpty()) {
            return 0;
        }
        return jdbc.update("DELETE FROM subscription WHERE email = ?", emails.get(0));
    }

    /** 상태별 행 수 {active, pending}. 관리용이며 주소는 꺼내지 않는다. */
    public Map<String, Integer> countByStatus() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("active", 0);
        counts.put("pending", 0);
        jdbc.query("SELECT status, COUNT(*) AS n FROM subscription GROUP BY status",
                rs -> { counts.put(rs.getString("status").toLowerCase(Locale.ROOT), rs.getInt("n")); });
        return counts;
    }

    /** 확인 기한(24시간)이 지난 PENDING 을 지우고 지운 행 수를 돌려준다. */
    public int purgeExpiredPending() {
        return jdbc.update("DELETE FROM subscription WHERE status = 'PENDING' AND confirm_expires_at < NOW()");
    }

    /**
     * 주간 요약 차례가 된 구독 한 행.
     *
     * @param since 이 시각 이후 처음 들어온 정책을 '새 정책'으로 센다
     */
    public record DueSubscription(long id, String email, int age, String sido, Long income, String job,
                                  String unsubscribeToken, LocalDateTime since) {}

    /** @param expired 확인 링크가 만료됐는지(DB 시각 기준) */
    public record PendingRow(long id, String email, boolean expired) {}
}
