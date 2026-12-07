package kr.hojun.policymatch.page;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import kr.hojun.policymatch.category.CategoryCatalog;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 정책 상세 페이지(/p/{id})가 읽는 데이터.
 *
 *  - 비활성 정책(선정 규칙에서 빠진 것)은 내주지 않는다 → 페이지는 404. 매칭 목록 · 상세 API 와 같은 기준이다.
 *  - 마감이 지난 정책은 내준다. 공유된 링크가 마감 다음 날 404 가 되면 받은 사람이 이유를 모르기 때문이다.
 *    대신 페이지가 "마감"을 보여 준다.
 *  - 정책 하나당 기본 키 조회 1번 + 칩 조회 1번이라 매칭 SQL 처럼 무겁지 않다.
 *
 * 배경: docs/decisions.md D-014 · D-030
 */
@Repository
public class PolicyPageRepository {

    private static final String PAGE_SQL = """
            SELECT id, source, title, category_large, category_medium, supervising_org,
                   description, support_content, apply_method, extra_qualification,
                   min_age, max_age, earn_cnd_se_cd, earn_min_amt, earn_max_amt, earn_etc_cn,
                   apply_period_text, apply_period_cd, apply_start_date, apply_end_date,
                   apply_url, ref_url
            FROM policy
            WHERE id = :id AND active = TRUE AND hidden = FALSE
            """;

    /** 열린 탭의 칩만 읽는다. 매칭 결과(PolicyMatchRepository.CATEGORIES_SQL)와 같은 기준이다. */
    private static final String CHIPS_SQL = """
            SELECT category_code
            FROM policy_category
            WHERE policy_id = :id AND category_code IN (:openChips)
            ORDER BY category_code
            """;

    /**
     * sitemap.xml 후보: 색인을 허용하는 출처의 활성 · 숨기지 않은 정책. 마감 판단은 SearchIndexRule 이 한다(규칙을 한 곳에 둔다).
     * updated_at 은 원본 내용이 바뀔 때만 바뀐다(ON UPDATE CURRENT_TIMESTAMP, 같은 값으로 UPSERT 하면 그대로). DB 시간대는 한국 시간.
     */
    private static final String SITEMAP_SQL = """
            SELECT id, source, apply_end_date, DATE(updated_at) AS last_modified
            FROM policy
            WHERE source IN (:sources) AND active = TRUE AND hidden = FALSE
            ORDER BY id
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final CategoryCatalog catalog;

    public PolicyPageRepository(NamedParameterJdbcTemplate jdbc, CategoryCatalog catalog) {
        this.jdbc = jdbc;
        this.catalog = catalog;
    }

    /** 없거나 비활성이거나 관리자가 숨겼으면(D-036) 빈 Optional. */
    public Optional<PolicyPageRow> find(long id) {
        Optional<PolicyPageRow> row = jdbc.query(PAGE_SQL, new MapSqlParameterSource("id", id), (rs, rowNum) ->
                        new PolicyPageRow(
                                rs.getLong("id"),
                                rs.getString("source"),
                                rs.getString("title"),
                                rs.getString("category_large"),
                                rs.getString("category_medium"),
                                rs.getString("supervising_org"),
                                rs.getString("description"),
                                rs.getString("support_content"),
                                rs.getString("apply_method"),
                                rs.getString("extra_qualification"),
                                rs.getObject("min_age", Integer.class),
                                rs.getObject("max_age", Integer.class),
                                rs.getString("earn_cnd_se_cd"),
                                rs.getObject("earn_min_amt", Long.class),
                                rs.getObject("earn_max_amt", Long.class),
                                rs.getString("earn_etc_cn"),
                                rs.getString("apply_period_text"),
                                rs.getString("apply_period_cd"),
                                rs.getObject("apply_start_date", LocalDate.class),
                                rs.getObject("apply_end_date", LocalDate.class),
                                rs.getString("apply_url"),
                                rs.getString("ref_url"),
                                List.of()))
                .stream()
                .findFirst();
        if (row.isEmpty()) {
            return row;
        }
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("openChips", catalog.openChipCodes());
        List<String> chips = jdbc.queryForList(CHIPS_SQL, params, String.class);
        return Optional.of(row.get().withChips(chips));
    }

    /** sitemap.xml 후보(SITEMAP_SQL). sources 는 SearchIndexRule.INDEXABLE_SOURCES 를 넘긴다. */
    List<SitemapEntry> sitemapCandidates(Collection<String> sources) {
        return jdbc.query(SITEMAP_SQL, new MapSqlParameterSource("sources", sources), (rs, rowNum) ->
                new SitemapEntry(
                        rs.getLong("id"),
                        rs.getString("source"),
                        rs.getObject("apply_end_date", LocalDate.class),
                        rs.getObject("last_modified", LocalDate.class)));
    }
}
