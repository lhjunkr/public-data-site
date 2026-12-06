package kr.hojun.policymatch.match;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.hojun.policymatch.category.CategoryCatalog;
import kr.hojun.policymatch.collect.Source;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 정책 매칭 SQL 과 관련 조회.
 *
 * 매칭 SQL 은 손으로 작성 · 검증한 SQL 을 그대로 옮긴 것이다.
 * 값은 문자열로 이어 붙이지 않고 이름 붙은 파라미터(:age, :sido, :income)로 넘기므로 SQL 인젝션이 불가능하다.
 * 비활성 정책(선정 규칙에서 빠진 것, p.active = FALSE)은 결과에 내보내지 않는다(D-014).
 * 관리자가 숨긴 정책(p.hidden = TRUE)도 내보내지 않는다(D-036). 상세 조회 · 신청처 이동도 같다.
 *
 * [나이 (D-015)] age_limit_yn 표시값은 보지 않고 나이 값만 본다.
 *  - 최소 · 최대가 0 또는 NULL 이면 그쪽 경계가 없다. 0/0 = 제한 없음, 18/0 = 18세 이상, 0/39 = 39세 이하.
 *  - 최소 > 최대(둘 다 0 아님)는 값이 뒤집혀 판단할 수 없으므로 결과에 포함한다(D-001).
 *
 * [소득 (D-016)] 금액은 정규화 때 만원 단위로 통일돼 있다. 금액 비교(0043002) 정책은 상한을 기준으로 본다.
 *  - 상한이 없으면(0/NULL) 판단불가.
 *  - 상한을 넘으면 미충족.
 *  - 상한 이하인데 하한이 있으면(> 0) 판단불가. 하한 칸에 다른 대상의 기준이 들어간 사례가 있기 때문이다
 *    (예: 청년 4,000 / 신혼부부 6,000). 상한을 넘는 경우는 어느 쪽으로 해석해도 미충족이다.
 *
 * [지역 (D-027)] 시도 단위 표(policy_sido)만 본다. 시군구 단위 policy_region 과 region 을 조인하면
 * 정책마다 그 시도의 지역 코드 수만큼 확인하느라 느렸다(측정 기록: docs/performance.md).
 *
 * [분류 (D-018)] 열린 탭의 칩(:openChips)을 하나라도 가진 정책만 낸다.
 *  - 닫힌 탭(일자리)의 칩만 가진 정책과 분류가 없는 정책은 나오지 않는다.
 *  - 결과마다 열린 칩 코드 목록(categories)을 붙인다. 화면은 이것으로 탭 · 칩별 건수를 센다.
 *
 * [취업 상태 (D-021)] 코드 뜻은 온통청년 공식 코드표(jobCd)로 확인했다.
 *  - :job 이 null 이면 거르지 않는다.
 *  - 있으면 '제한없음'(0013010)이나 고른 코드를 하나라도 가진 정책만 낸다.
 *  - 실측 결과 코드가 없는 정책, 제한없음과 다른 코드가 함께 붙은 정책은 0건이라 따로 처리하지 않는다.
 *
 * [출처 (D-029)] 출처가 달라도 같은 SQL 로 거른다. 공고형 출처(K-Startup 등)는 정규화 때 나이가 없으면 비우고,
 * 소득을 비우고, 취업 상태를 '제한없음'으로 저장했다. 그래서 SQL 을 고치지 않아도
 * 소득은 판단불가, 취업 상태는 통과가 된다. 결과에는 출처 코드를 붙인다.
 *
 * [긴 글 (D-027)] support_content · extra_qualification 은 목록 조회에서 읽지 않는다.
 *  - 지원 내용은 상세 조회({@link #findDetail})로 정책 하나씩만 내준다.
 *  - '확인 필요'(needsCheck)는 SQL 에서 참/거짓으로 계산해 내보낸다.
 *
 * [정렬 · 배지 (D-033)] 서버가 내보내는 순서가 곧 화면의 "인기순"이다.
 * "마감 임박순"은 화면이 받은 목록을 마감일로 다시 정렬한다(전체 결과가 이미 화면에 있으므로 서버를 다시 부르지 않는다).
 *  - 인기 = 원본 조회수(온통청년 inqCnt)가 많은 순. 조회수가 없는 공고형 출처는 NULL 이라 DESC 정렬에서 맨 뒤로 간다.
 *  - 조회수가 같거나 없으면 마감이 가까운 순 → 상시(마감일 없음) → id 순.
 *    이 덕분에 공공기관 채용 탭에서 오래된 상시 공고가 번호 순으로 앞에 오던 문제도 풀린다.
 *  - 나이 무관(age_free)은 위 나이 조건과 같은 규칙으로 계산한다. 원본에 나이 칸이 있는 출처(:ageSources)만 참이 될 수 있다.
 *    마이홈 · 잡알리오 · 지방공공기관은 나이 칸이 없어 비워 둔 것이라 "제한 없음"이 아니라 "모름"이다.
 *  - 신청기간 확인(period_needs_check): 마감일이 없는데 온통청년 신청기간 구분이 '마감'(0057003)인 정책.
 *    결과에서 빼지 않고 표시만 한다. 0057003 에도 지금 운영 중인 정책(국민내일배움카드 · 구직급여 등)이 섞여 있기 때문이다(실측).
 */
@Repository
public class PolicyMatchRepository {

    private static final String MATCH_SQL = """
            SELECT p.id, p.source, p.title, p.category_large, p.category_medium,
                   p.apply_period_text, p.apply_start_date, p.apply_end_date, p.apply_url, p.ref_url,
                   p.earn_cnd_se_cd, p.earn_etc_cn,
                   (p.extra_qualification IS NOT NULL AND TRIM(p.extra_qualification) <> '') AS needs_check,
                   (p.source IN (:ageSources)
                      AND COALESCE(p.min_age, 0) = 0 AND COALESCE(p.max_age, 0) = 0) AS age_free,
                   (p.apply_end_date IS NULL AND p.apply_period_cd = '0057003') AS period_needs_check,
                   CASE
                     WHEN p.earn_cnd_se_cd = '0043001'                              THEN 'MET'
                     WHEN p.earn_cnd_se_cd IS NULL OR p.earn_cnd_se_cd <> '0043002' THEN 'UNKNOWN'
                     WHEN COALESCE(p.earn_max_amt, 0) = 0                           THEN 'UNKNOWN'
                     WHEN :income IS NULL                                           THEN 'UNKNOWN'
                     WHEN :income > p.earn_max_amt                                  THEN 'NOT_MET'
                     WHEN COALESCE(p.earn_min_amt, 0) > 0                           THEN 'UNKNOWN'
                     ELSE                                                                'MET'
                   END AS income_status
            FROM policy p
            WHERE p.active = TRUE AND p.hidden = FALSE
              AND ( ( (p.min_age IS NULL OR p.min_age = 0 OR p.min_age <= :age)
                      AND (p.max_age IS NULL OR p.max_age = 0 OR :age <= p.max_age) )
                    OR (p.max_age > 0 AND p.min_age > p.max_age) )
              AND ( p.apply_end_date IS NULL OR p.apply_end_date >= CURDATE() )
              AND EXISTS (
                    SELECT 1 FROM policy_sido ps
                    WHERE ps.policy_id = p.id AND ps.sido = :sido )
              AND EXISTS (
                    SELECT 1 FROM policy_category pc
                    WHERE pc.policy_id = p.id AND pc.category_code IN (:openChips) )
              AND ( :job IS NULL
                    OR EXISTS (
                        SELECT 1 FROM policy_job pj
                        WHERE pj.policy_id = p.id AND pj.job_code IN ('0013010', :job) ) )
            ORDER BY p.view_count DESC, p.apply_end_date IS NULL, p.apply_end_date, p.id
            """;

    /** 결과에 포함된 정책들의 열린 칩 코드. IN (:ids) 는 목록 길이만큼 ? 로 펼쳐진다. */
    private static final String CATEGORIES_SQL = """
            SELECT policy_id, category_code
            FROM policy_category
            WHERE policy_id IN (:ids) AND category_code IN (:openChips)
            ORDER BY policy_id, category_code
            """;

    /** 상세 조회. 비활성 · 숨긴 정책은 목록과 마찬가지로 상세로도 내주지 않는다. */
    private static final String DETAIL_SQL = """
            SELECT id, title, support_content
            FROM policy
            WHERE id = :id AND active = TRUE AND hidden = FALSE
            """;

    /**
     * 신청처 이동(/go/{id})에 쓸 두 주소. 비활성 정책도 돌려준다.
     * 열어 둔 화면의 링크를 정책이 내려간 다음 날 눌러도, 404 보다는 원래 가려던 곳으로 보내는 편이 낫기 때문이다.
     * 숨긴 정책은 돌려주지 않는다(D-036). 숨기는 이유가 '잘못된 주소 · 내용'일 수 있어 그곳으로 보내면 안 된다.
     */
    private static final String LINKS_SQL = """
            SELECT apply_url, ref_url
            FROM policy
            WHERE id = :id AND hidden = FALSE
            """;

    /**
     * 매칭 결과 캐시의 소득 구간({@link MatchResultCache#incomeBucket})을 나누는 경계값.
     * MATCH_SQL 에서 "소득 > earn_max_amt" 비교를 하는 정책(금액 비교 0043002 · 상한 > 0)의 상한만 모은다.
     * 나이 · 지역으로 거르지 않고 활성 정책 전체에서 모은다. 경계가 많아지면 구간이 잘게 나뉠 뿐 결과는 틀리지 않는다.
     */
    private static final String INCOME_THRESHOLDS_SQL = """
            SELECT DISTINCT earn_max_amt
            FROM policy
            WHERE active = TRUE AND earn_cnd_se_cd = '0043002' AND earn_max_amt > 0
            ORDER BY earn_max_amt
            """;

    /** 원본에 나이 칸이 있는 출처. 이 출처들만 "나이 무관"이라고 말할 수 있다. */
    static final List<String> AGE_SOURCES = List.of(Source.YOUTH.code(), Source.KSTARTUP.code());

    private final NamedParameterJdbcTemplate jdbc;
    private final CategoryCatalog catalog;

    public PolicyMatchRepository(NamedParameterJdbcTemplate jdbc, CategoryCatalog catalog) {
        this.jdbc = jdbc;
        this.catalog = catalog;
    }

    public List<MatchedPolicy> match(int age, String sido, Long income, String job) {
        List<String> openChips = catalog.openChipCodes();
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("age", age)
                .addValue("sido", sido)
                .addValue("income", income)    // null 이면 SQL 에서 :income IS NULL 이 참
                .addValue("job", job)          // null 이면 :job IS NULL 이 참 → 취업 상태로 거르지 않는다
                .addValue("openChips", openChips)
                .addValue("ageSources", AGE_SOURCES);

        List<MatchedPolicy> policies = jdbc.query(MATCH_SQL, params, (rs, rowNum) -> {
            IncomeStatus status = IncomeStatus.valueOf(rs.getString("income_status"));
            String earnEtc = rs.getString("earn_etc_cn");
            return new MatchedPolicy(
                    rs.getLong("id"),
                    rs.getString("title"),
                    rs.getString("category_large"),
                    rs.getString("category_medium"),
                    rs.getString("apply_period_text"),
                    rs.getString("apply_url"),
                    rs.getString("ref_url"),
                    status,
                    "0043003".equals(rs.getString("earn_cnd_se_cd")) ? earnEtc : null,
                    rs.getBoolean("needs_check"),
                    List.of(),
                    rs.getString("source"),
                    rs.getObject("apply_start_date", LocalDate.class),
                    rs.getObject("apply_end_date", LocalDate.class),
                    rs.getBoolean("age_free"),
                    rs.getBoolean("period_needs_check"));
        });
        if (policies.isEmpty()) {
            return policies;
        }

        Map<Long, List<String>> chipsById = new HashMap<>();
        MapSqlParameterSource categoryParams = new MapSqlParameterSource()
                .addValue("ids", policies.stream().map(MatchedPolicy::id).toList())
                .addValue("openChips", openChips);
        jdbc.query(CATEGORIES_SQL, categoryParams, (RowCallbackHandler) rs ->
                chipsById.computeIfAbsent(rs.getLong("policy_id"), id -> new ArrayList<>())
                        .add(rs.getString("category_code")));

        return policies.stream()
                .map(p -> p.withCategories(chipsById.getOrDefault(p.id(), List.of())))
                .toList();
    }

    /** 없거나 비활성이면 빈 Optional. queryForObject 는 0건일 때 예외(→ 500)를 던지므로 쓰지 않는다. */
    public Optional<PolicyDetail> findDetail(long id) {
        return jdbc.query(DETAIL_SQL, new MapSqlParameterSource("id", id), (rs, rowNum) -> new PolicyDetail(
                        rs.getLong("id"),
                        rs.getString("title"),
                        rs.getString("support_content")))
                .stream()
                .findFirst();
    }

    /** 신청처 이동(/go/{id})에 쓸 주소. 없는 id 면 빈 Optional. */
    public Optional<PolicyLinks> findLinks(long id) {
        return jdbc.query(LINKS_SQL, new MapSqlParameterSource("id", id), (rs, rowNum) -> new PolicyLinks(
                        rs.getString("apply_url"),
                        rs.getString("ref_url")))
                .stream()
                .findFirst();
    }

    /** 소득 상한 경계값(오름차순). 매칭 결과 캐시가 쓴다. */
    public long[] incomeThresholds() {
        return jdbc.queryForList(INCOME_THRESHOLDS_SQL, new MapSqlParameterSource(), Long.class).stream()
                .mapToLong(Long::longValue)
                .toArray();
    }

    /** 시도 코드가 있는지 확인한다. 없는 코드(예: 통합 전 옛 코드 "46")에 빈 결과 대신 400 을 주려고 쓴다. */
    public boolean sidoExists(String sido) {
        Boolean exists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM region WHERE sido = :sido)",
                new MapSqlParameterSource("sido", sido), Boolean.class);
        return Boolean.TRUE.equals(exists);
    }
}
