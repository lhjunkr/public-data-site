package kr.hojun.policymatch.usage;

import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * usage_daily 테이블 읽기 · 쓰기.
 *
 * 쓰기는 "있으면 더하고 없으면 넣기"(INSERT ... ON DUPLICATE KEY UPDATE)다. 그래서
 *  - 같은 날 여러 번 써도(1분마다) 합계가 맞고,
 *  - 앱 서버가 여러 대가 되어도 각자 더하기만 하므로 서로 덮어쓰지 않는다.
 * 한 번에 쓰는 칸들은 한 트랜잭션으로 묶는다. 중간에 실패하면 전부 취소되므로, UsageCounter 가 값을 되돌려
 * 다시 써도 두 번 더해지지 않는다.
 * VALUES(cnt) 대신 행 별칭(AS n)을 쓴다. MySQL 8.0.20 부터 VALUES() 는 권장되지 않는다.
 *
 * 배경: docs/decisions.md D-024
 */
@Repository
public class UsageStore {

    private static final String UPSERT_SQL = """
            INSERT INTO usage_daily (stat_date, metric, dim, cnt) VALUES (?, ?, ?, ?) AS n
            ON DUPLICATE KEY UPDATE cnt = usage_daily.cnt + n.cnt
            """;

    private static final String SINCE_SQL = """
            SELECT stat_date, metric, dim, cnt
            FROM usage_daily
            WHERE stat_date >= ?
            ORDER BY stat_date DESC, metric, cnt DESC, dim
            """;

    private final JdbcTemplate jdbc;

    public UsageStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void add(List<UsageCount> rows) {
        jdbc.batchUpdate(UPSERT_SQL, rows, rows.size(), (ps, c) -> {
            ps.setObject(1, c.date());
            ps.setString(2, c.metric());
            ps.setString(3, c.dim());
            ps.setLong(4, c.count());
        });
    }

    /** from(포함) 이후 날짜의 모든 칸. 최근 날짜부터, 지표별로 많은 순. */
    public List<UsageCount> since(LocalDate from) {
        return jdbc.query(SINCE_SQL, (rs, rowNum) -> new UsageCount(
                rs.getObject("stat_date", LocalDate.class),
                rs.getString("metric"),
                rs.getString("dim"),
                rs.getLong("cnt")), from);
    }
}
