package kr.hojun.policymatch.collect;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/**
 * 수집 실행 기록(collect_run)을 관리한다. 출처(source)별로 기록하고 조회한다.
 *
 * 시작할 때 RUNNING 으로 한 행을 만들고, 끝나면 SUCCESS 또는 FAILED 로 바꾼다.
 * 수집 도중 앱이 꺼지면 RUNNING 으로 남는데, 성공이 아니므로 정규화 기준으로 쓰이지 않는다.
 *
 * 배경: docs/decisions.md D-017 · D-029
 */
@Repository
public class CollectRunStore {

    public static final String SUCCESS = "SUCCESS";
    public static final String FAILED = "FAILED";

    private static final int MESSAGE_MAX = 500;

    private final JdbcTemplate jdbc;

    public CollectRunStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 실행 기록을 만들고 id 를 돌려준다.
     * id 를 LAST_INSERT_ID() 로 따로 조회하지 않는 이유: 커넥션 풀에서 다른 커넥션을 받으면 엉뚱한 값이 나오기 때문이다.
     */
    public long start(Source source, LocalDateTime startedAt) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO collect_run (source, started_at, status) VALUES (?, ?, 'RUNNING')",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, source.code());
            ps.setTimestamp(2, Timestamp.valueOf(startedAt));
            return ps;
        }, key);
        return key.getKey().longValue();
    }

    /**
     * 이 출처에서 마지막으로 성공한 수집의 시작 시각을 "yyyy-MM-dd HH:mm" 문자열로 돌려준다. 성공한 수집이 없으면 빈 Optional.
     * 다른 출처의 성공 기록은 보지 않는다.
     *
     * 문자열 변환을 DB(DATE_FORMAT)에서 하는 이유: DATETIME 을 자바 Timestamp 로 읽으면
     * JDBC 드라이버가 연결 시간대(serverTimezone=Asia/Seoul)와 JVM 시간대의 차이만큼 시각을 옮긴다.
     * 운영 서버는 JVM 도 한국 시간이라 차이가 없지만, CI 는 JVM 이 UTC 라 9시간 밀린다(실제로 CI 가 실패했었다).
     * 저장된 값(한국 시간)을 그대로 보여 주려면 DB 에서 문자열로 꺼내는 편이 확실하다.
     */
    public Optional<String> lastSuccessStartedAt(Source source) {
        String text = jdbc.queryForObject("""
                SELECT DATE_FORMAT(MAX(started_at), '%Y-%m-%d %H:%i') FROM collect_run
                WHERE source = ? AND status = 'SUCCESS'
                """, String.class, source.code());
        return Optional.ofNullable(text);
    }

    /**
     * 실행 기록 한 줄(관리자 화면용). 시각은 lastSuccessStartedAt 과 같은 이유로 DB 에서 문자열로 꺼낸다.
     *
     * @param status    RUNNING · SUCCESS · FAILED. 앱이 수집 도중 꺼지면 RUNNING 으로 남는다
     * @param totCount  API 가 알려준 전체 건수(끝나기 전에는 null)
     * @param itemsSeen 실제로 받은 건수(끝나기 전에는 null)
     * @param message   실패 사유(성공이면 보통 null)
     */
    public record RunRow(long id, String source, String status, String startedAt, String finishedAt,
                         Integer totCount, Integer itemsSeen, String message) {}

    private static final String RUN_SELECT = """
            SELECT id, source, status,
                   DATE_FORMAT(started_at, '%Y-%m-%d %H:%i:%s') AS started_text,
                   DATE_FORMAT(finished_at, '%Y-%m-%d %H:%i:%s') AS finished_text,
                   tot_count, items_seen, message
            FROM collect_run
            """;

    private static final RowMapper<RunRow> RUN_ROW = (rs, i) -> new RunRow(
            rs.getLong("id"), rs.getString("source"), rs.getString("status"),
            rs.getString("started_text"), rs.getString("finished_text"),
            rs.getObject("tot_count", Integer.class), rs.getObject("items_seen", Integer.class),
            rs.getString("message"));

    /** 이 출처의 가장 최근 실행(성공 · 실패 · 실행 중 모두). 한 번도 없으면 빈 Optional. */
    public Optional<RunRow> lastRun(Source source) {
        return jdbc.query(RUN_SELECT + "WHERE source = ? ORDER BY started_at DESC, id DESC LIMIT 1",
                RUN_ROW, source.code()).stream().findFirst();
    }

    /** 모든 출처의 최근 실행 limit 건(새것부터). */
    public List<RunRow> recent(int limit) {
        return jdbc.query(RUN_SELECT + "ORDER BY started_at DESC, id DESC LIMIT ?", RUN_ROW, limit);
    }

    public void finish(long id, String status, int totCount, int itemsSeen, String message) {
        String msg = message == null || message.length() <= MESSAGE_MAX ? message : message.substring(0, MESSAGE_MAX);
        jdbc.update("""
                UPDATE collect_run
                SET finished_at = NOW(), status = ?, tot_count = ?, items_seen = ?, message = ?
                WHERE id = ?
                """, status, totCount, itemsSeen, msg, id);
    }
}
