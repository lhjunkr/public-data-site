package kr.hojun.policymatch.admin;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.hojun.policymatch.collect.Source;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 관리자 화면이 쓰는 정책 조회 · 숨김(policy.hidden).
 *
 * 숨김은 active 와 따로 둔다. active 는 정규화가 매일 다시 정하지만 hidden 은 관리자만 바꾼다(V16 주석 참고).
 * 숨김 · 해제는 updated_at 을 그대로 둔다(updated_at = updated_at). updated_at 은 '원본 내용이 바뀐 시각'이라
 * 관리자 조작으로 바뀌면 안 된다. 칸에 ON UPDATE CURRENT_TIMESTAMP 가 걸려 있어, 직접 같은 값을 넣어야 자동 갱신이 일어나지 않는다.
 *
 * 배경: docs/decisions.md D-036
 */
@Repository
public class AdminPolicyStore {

    /** 검색 결과 최대 건수. 관리자가 고를 정책을 찾는 용도라 많을 필요가 없다. */
    static final int SEARCH_LIMIT = 30;

    /** 숨긴 목록 최대 건수. 이보다 많아지면 숨김이 아니라 수집 · 정규화 규칙을 고쳐야 한다. */
    static final int HIDDEN_LIMIT = 200;

    private static final String ITEM_SELECT = """
            SELECT id, source, policy_no, title, active, hidden, hidden_reason,
                   DATE_FORMAT(hidden_at, '%Y-%m-%d %H:%i') AS hidden_text
            FROM policy
            """;

    private static final RowMapper<AdminPolicyItem> ITEM = (rs, i) -> new AdminPolicyItem(
            rs.getLong("id"), rs.getString("source"), labelOf(rs.getString("source")), rs.getString("policy_no"),
            rs.getString("title"), rs.getBoolean("active"), rs.getBoolean("hidden"),
            rs.getString("hidden_reason"), rs.getString("hidden_text"));

    private final NamedParameterJdbcTemplate jdbc;

    public AdminPolicyStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 번호(우리 id) · 원본 식별자 · 제목 일부로 찾는다. 숨긴 것 → 활성 → 최신 순.
     * 제목은 LIKE 로 찾되 사용자가 넣은 % · _ 는 글자 그대로 찾도록 이스케이프한다(값은 파라미터로 넘겨 인젝션은 없다).
     */
    public List<AdminPolicyItem> search(String q) {
        long id = q.matches("[0-9]{1,18}") ? Long.parseLong(q) : -1;
        String like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return jdbc.query(ITEM_SELECT + """
                WHERE id = :id OR policy_no = :q OR title LIKE :like
                ORDER BY hidden DESC, active DESC, id DESC
                LIMIT :limit
                """, new MapSqlParameterSource()
                .addValue("id", id).addValue("q", q).addValue("like", like).addValue("limit", SEARCH_LIMIT), ITEM);
    }

    /** 지금 숨겨 둔 정책. 최근에 숨긴 것부터. */
    public List<AdminPolicyItem> hidden() {
        return jdbc.query(ITEM_SELECT + "WHERE hidden = TRUE ORDER BY hidden_at DESC, id DESC LIMIT :limit",
                new MapSqlParameterSource("limit", HIDDEN_LIMIT), ITEM);
    }

    public Optional<AdminPolicyItem> find(long id) {
        return jdbc.query(ITEM_SELECT + "WHERE id = :id", new MapSqlParameterSource("id", id), ITEM)
                .stream().findFirst();
    }

    /** 숨긴다. 이미 숨긴 정책이면 사유 · 시각을 새로 적는다. 정책이 없으면 0 을 돌려준다. */
    public int hide(long id, String reason) {
        return jdbc.update("""
                UPDATE policy
                SET hidden = TRUE, hidden_reason = :reason, hidden_at = NOW(), updated_at = updated_at
                WHERE id = :id
                """, new MapSqlParameterSource().addValue("id", id).addValue("reason", reason));
    }

    /** 숨김을 푼다. 정책이 없으면 0 을 돌려준다. */
    public int unhide(long id) {
        return jdbc.update("""
                UPDATE policy
                SET hidden = FALSE, hidden_reason = NULL, hidden_at = NULL, updated_at = updated_at
                WHERE id = :id
                """, new MapSqlParameterSource("id", id));
    }

    /**
     * 출처별 정책 수.
     *
     * @return shown = 사용자에게 보이는 수(활성이고 숨기지 않음), hidden = 숨긴 수. 정책이 없는 출처는 0, 0
     */
    public Map<Source, PolicyCounts> countsBySource() {
        Map<Source, PolicyCounts> counts = new EnumMap<>(Source.class);
        for (Source s : Source.values()) {
            counts.put(s, new PolicyCounts(0, 0));
        }
        jdbc.getJdbcOperations().query("""
                SELECT source,
                       SUM(active = TRUE AND hidden = FALSE) AS shown,
                       SUM(hidden = TRUE)                    AS hidden
                FROM policy
                GROUP BY source
                """, (RowCallbackHandler) rs -> {
            String code = rs.getString("source");
            PolicyCounts c = new PolicyCounts(rs.getInt("shown"), rs.getInt("hidden"));
            for (Source s : Source.values()) {
                if (s.code().equals(code)) {
                    counts.put(s, c);
                }
            }
        });
        return counts;
    }

    public record PolicyCounts(int shown, int hidden) {}

    /** DB 에 모르는 출처 코드가 있으면(이전 버전이 넣은 값 등) 코드를 그대로 이름으로 쓴다. */
    private static String labelOf(String code) {
        return Arrays.stream(Source.values()).filter(s -> s.code().equals(code))
                .findFirst().map(Source::label).orElse(code);
    }
}
