package kr.hojun.policymatch.member;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.hojun.policymatch.category.CategoryCatalog;
import kr.hojun.policymatch.page.PolicyPageRow;
import kr.hojun.policymatch.page.PolicyPageView;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 회원의 즐겨찾기(member_favorite 테이블).
 *
 *  - 테이블에는 정책 번호만 있다. 목록은 policy 와 조인해 현재 제목 · 분류 · 마감일을 준다.
 *  - 상한은 브라우저 저장본과 같은 200개(favorites.js 의 MAX). 합칠 때 넘치는 것은 버린다.
 *  - 비활성 정책(원본에서 내려감)도 목록에 남긴다. 브라우저 저장본과 같은 동작이다(누르면 상세 페이지가 404 안내).
 *  - 관리자가 숨긴 정책(D-036)은 목록에서 뺀다. 숨기는 이유가 제목 · 내용 자체의 문제일 수 있어 제목도 보여 주지 않는다.
 *    즐겨찾기 줄은 지우지 않으므로 숨김을 풀면 다시 보인다.
 *
 * 배경: docs/decisions.md D-031
 */
@Repository
public class FavoriteStore {

    public static final int MAX = 200;

    /** 신청기간 구분 코드 '마감'(PolicyPageView.PERIOD_CLOSED_CODE 와 같은 값). */
    private static final String PERIOD_CLOSED_CODE = "0057003";

    private static final String LIST_SQL = """
            SELECT p.id, p.source, p.title, p.category_large, p.category_medium,
                   p.apply_period_cd, p.apply_start_date, p.apply_end_date, f.created_at
            FROM member_favorite f
            JOIN policy p ON p.id = f.policy_id
            WHERE f.member_id = :memberId AND p.hidden = FALSE
            ORDER BY f.created_at DESC, p.id DESC
            """;

    /** 열린 탭의 칩만 읽는다(상세 페이지 · 매칭 결과와 같은 기준). */
    private static final String CHIPS_SQL = """
            SELECT pc.policy_id, pc.category_code
            FROM member_favorite f
            JOIN policy_category pc ON pc.policy_id = f.policy_id
            WHERE f.member_id = :memberId AND pc.category_code IN (:openChips)
            ORDER BY pc.policy_id, pc.category_code
            """;

    public enum AddResult { ADDED, ALREADY, NO_POLICY, FULL }

    private final NamedParameterJdbcTemplate jdbc;
    private final CategoryCatalog catalog;
    private final int max;

    @Autowired
    public FavoriteStore(NamedParameterJdbcTemplate jdbc, CategoryCatalog catalog) {
        this(jdbc, catalog, MAX);
    }

    /** 테스트용: 상한을 작게 잡는다. */
    FavoriteStore(NamedParameterJdbcTemplate jdbc, CategoryCatalog catalog, int max) {
        this.jdbc = jdbc;
        this.catalog = catalog;
        this.max = max;
    }

    public int max() {
        return max;
    }

    public List<FavoriteItem> list(long memberId) {
        MapSqlParameterSource params = new MapSqlParameterSource("memberId", memberId);
        Map<Long, List<String>> chips = new HashMap<>();
        List<String> open = catalog.openChipCodes();
        if (!open.isEmpty()) {
            jdbc.query(CHIPS_SQL, new MapSqlParameterSource("memberId", memberId).addValue("openChips", open),
                    rs -> {
                        chips.computeIfAbsent(rs.getLong("policy_id"), k -> new ArrayList<>())
                                .add(rs.getString("category_code"));
                    });
        }
        return jdbc.query(LIST_SQL, params, (rs, rowNum) -> {
            long id = rs.getLong("id");
            LocalDate start = rs.getObject("apply_start_date", LocalDate.class);
            LocalDate end = rs.getObject("apply_end_date", LocalDate.class);
            String periodCd = rs.getString("apply_period_cd");
            PolicyPageRow row = new PolicyPageRow(id, rs.getString("source"), rs.getString("title"),
                    rs.getString("category_large"), rs.getString("category_medium"),
                    null, null, null, null, null, null, null, null, null, null, null, null, periodCd,
                    start, end, null, null, chips.getOrDefault(id, List.of()));
            Timestamp savedAt = rs.getTimestamp("created_at");
            return new FavoriteItem(
                    id,
                    row.title(),
                    PolicyPageView.categoryText(row, catalog),
                    row.source(),
                    start == null ? null : start.toString(),
                    end == null ? null : end.toString(),
                    end == null && PERIOD_CLOSED_CODE.equals(periodCd),
                    savedAt == null ? 0L : savedAt.getTime());
        });
    }

    public int count(long memberId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM member_favorite WHERE member_id = :memberId",
                new MapSqlParameterSource("memberId", memberId), Integer.class);
        return n == null ? 0 : n;
    }

    /** 하나 저장한다. 이미 있으면 ALREADY(그대로 둠), 없는 정책이면 NO_POLICY, 상한에 닿았으면 FULL. */
    public AddResult add(long memberId, long policyId) {
        MapSqlParameterSource params = new MapSqlParameterSource("memberId", memberId).addValue("policyId", policyId);
        if (!policyExists(policyId)) {
            return AddResult.NO_POLICY;
        }
        Integer have = jdbc.queryForObject("""
                SELECT COUNT(*) FROM member_favorite WHERE member_id = :memberId AND policy_id = :policyId
                """, params, Integer.class);
        if (have != null && have > 0) {
            return AddResult.ALREADY;
        }
        if (count(memberId) >= max) {
            return AddResult.FULL;
        }
        jdbc.update("""
                INSERT INTO member_favorite (member_id, policy_id) VALUES (:memberId, :policyId)
                ON DUPLICATE KEY UPDATE policy_id = policy_id
                """, params);
        return AddResult.ADDED;
    }

    /** 하나 해제한다. 없어도 오류가 아니다(두 기기에서 동시에 눌러도 결과가 같게). */
    public void remove(long memberId, long policyId) {
        jdbc.update("DELETE FROM member_favorite WHERE member_id = :memberId AND policy_id = :policyId",
                new MapSqlParameterSource("memberId", memberId).addValue("policyId", policyId));
    }

    /**
     * 브라우저 목록을 서버 목록에 합친다(합집합). 로그인 직후 한 번만 부른다.
     * 없는 정책 번호는 버린다. 상한을 넘으면 앞에서부터(브라우저에서 최근에 저장한 순) 채우고 나머지는 버린다.
     *
     * @return 새로 더한 수
     */
    public int merge(long memberId, List<Long> policyIds) {
        Set<Long> wanted = new LinkedHashSet<>();
        for (Long id : policyIds) {
            if (id != null && id > 0) {
                wanted.add(id);
            }
        }
        if (wanted.isEmpty()) {
            return 0;
        }
        MapSqlParameterSource params = new MapSqlParameterSource("memberId", memberId).addValue("ids", wanted);
        Set<Long> already = new LinkedHashSet<>(jdbc.queryForList(
                "SELECT policy_id FROM member_favorite WHERE member_id = :memberId AND policy_id IN (:ids)",
                params, Long.class));
        Set<Long> existing = new LinkedHashSet<>(jdbc.queryForList(
                "SELECT id FROM policy WHERE id IN (:ids)", params, Long.class));
        int room = max - count(memberId);
        int added = 0;
        for (Long id : wanted) {
            if (room <= 0) {
                break;
            }
            if (already.contains(id) || !existing.contains(id)) {
                continue;
            }
            jdbc.update("""
                    INSERT INTO member_favorite (member_id, policy_id) VALUES (:memberId, :policyId)
                    ON DUPLICATE KEY UPDATE policy_id = policy_id
                    """, new MapSqlParameterSource("memberId", memberId).addValue("policyId", id));
            added++;
            room--;
        }
        return added;
    }

    private boolean policyExists(long policyId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM policy WHERE id = :id",
                new MapSqlParameterSource("id", policyId), Integer.class);
        return n != null && n > 0;
    }
}
