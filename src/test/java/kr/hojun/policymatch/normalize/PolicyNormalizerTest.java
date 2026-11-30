package kr.hojun.policymatch.normalize;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * D-014 선정 규칙 테스트. 시험용 원본을 policy_raw 에 넣고 정규화를 실제로 돌린다.
 *
 * - @Transactional: 테스트가 끝나면 전부 롤백된다. 로컬 DB 의 실제 데이터는 바뀌지 않는다.
 * - 수집 시각은 2099년으로 넣는다. 실제 데이터보다 항상 뒤이므로 LATEST 가 "마지막 성공 수집"이 되고,
 *   실제 원본은 선정 대상에서 빠진다(그래서 로컬 DB 에 데이터가 있어도 결과가 흔들리지 않는다).
 * - 선정 기준은 collect_run 의 마지막 SUCCESS 다(D-017). setUp 에서 LATEST 에 성공한 수집 기록을 넣는다.
 * - 이 정규화기는 온통청년(youth) 출처만 다룬다(D-029). 도우미는 모두 source = 'youth' 로 넣고 찾는다.
 * - 로컬 DB 에 실제 정책이 들어 있어도 결과가 같도록, setUp 에서 시험용(T-) 이 아닌 활성 정책을 먼저 비활성으로 둔다.
 *   그대로 두면 매 정규화가 실제 정책 수천 건을 비활성하려 해 대량 변경 감지(D-019 "12/8 추가")에 걸린다. CI 의 빈 DB 에서는 0건.
 */
@SpringBootTest
@Transactional
class PolicyNormalizerTest {

    private static final String LATEST = "2099-01-02 00:00:00";   // 마지막 성공 수집
    private static final String OLDER = "2099-01-01 00:00:00";    // 그 전 수집 = 이후로 안 보인 정책
    private static final String FAILED_AT = "2099-01-03 00:00:00"; // 성공 수집 뒤의 실패한 수집
    private static final String APPROVED = "0044002";
    private static final String NOT_APPROVED = "0044001";         // 승인(0044002)이 아닌 코드
    private static final String HOUSING = "주택 및 거주지";

    @Autowired JdbcTemplate jdbc;
    @Autowired PolicyNormalizer normalizer;

    @BeforeEach
    void setUp() {
        jdbc.update("UPDATE policy SET active = FALSE WHERE source = 'youth' AND active = TRUE AND policy_no NOT LIKE 'T-%'");
        //   정책번호            승인 코드      중분류                           수집 시각  신청기간
        raw("T-N-IN",          APPROVED,     HOUSING,                         LATEST,   null);
        raw("T-N-MULTI",       APPROVED,     "취업,전월세 및 주거급여 지원",      LATEST,   null);
        raw("T-N-EXPIRED",     APPROVED,     HOUSING,                         LATEST,   "20250101 ~ 20250131");
        raw("T-N-UNAPPROVED",  NOT_APPROVED, HOUSING,                         LATEST,   null);
        raw("T-N-OTHER-CAT",   APPROVED,     "취업",                           LATEST,   null);
        raw("T-N-GONE",        APPROVED,     HOUSING,                         OLDER,    null);
        run(LATEST, "SUCCESS");
    }

    // ---------- 선정 ----------

    @Test
    void 승인된_정책은_분류와_상관없이_적재하고_활성으로_둔다() {
        // D-018: 예전(D-014)에는 중분류 3개만 적재했다. 이제 분류는 화면에서 묶음표로 나눈다
        normalizer.normalize();

        assertTrue(active("T-N-IN"));
        assertTrue(active("T-N-MULTI"));
        assertTrue(active("T-N-OTHER-CAT"), "취업처럼 닫힌 탭의 분류여도 적재한다");
        assertFalse(exists("T-N-UNAPPROVED"), "승인되지 않은 정책은 적재하지 않는다");
        assertFalse(exists("T-N-GONE"), "마지막 성공 수집 이후로 안 보인 정책은 적재하지 않는다");
    }

    // ---------- 신청기간 구분 (12/20, D-033 ⑤) ----------

    @Test
    void 신청기간_구분_코드를_그대로_옮긴다() {
        // 온통청년은 상시(0057002) · 마감(0057003)이면 aplyYmd 를 비워 보낸다 → 날짜만으로는 둘을 구분할 수 없다
        jdbc.update("UPDATE policy_raw SET raw_json = JSON_SET(raw_json, '$.aplyPrdSeCd', '0057003') "
                + "WHERE source = 'youth' AND policy_no = 'T-N-IN'");
        normalizer.normalize();

        assertEquals("0057003", jdbc.queryForObject(
                "SELECT apply_period_cd FROM policy WHERE source = 'youth' AND policy_no = 'T-N-IN'", String.class));
        assertNull(jdbc.queryForObject(
                "SELECT apply_period_cd FROM policy WHERE source = 'youth' AND policy_no = 'T-N-MULTI'", String.class),
                "원본에 칸이 없으면 NULL");
        assertTrue(active("T-N-IN"), "마감 코드여도 비활성하지 않는다(매칭에서도 빼지 않음)");
    }

    // ---------- 분류 (D-018) ----------

    @Test
    void 중분류를_묶음표의_칩으로_연결한다() {
        normalizer.normalize();

        assertEquals(List.of("housing.house"), chips("T-N-IN"));
        assertEquals(List.of("housing.rent", "jobs.employment"), chips("T-N-MULTI"), "콤마 다중값은 칩 여러 개");
        assertEquals(List.of("jobs.employment"), chips("T-N-OTHER-CAT"));
    }

    @Test
    void 묶음표에_없는_중분류만_가진_정책은_분류_없이_적재한다() {
        raw("T-N-UNKNOWN", APPROVED, "새로운분류", LATEST, null);

        NormalizeResult result = normalizer.normalize();

        assertTrue(active("T-N-UNKNOWN"), "데이터는 남겨 둔다 (묶음표에 넣으면 다음 정규화부터 보인다)");
        assertTrue(chips("T-N-UNKNOWN").isEmpty());
        assertEquals(1, result.uncategorized());
    }

    @Test
    void 원_단위_소득_금액은_만원으로_바꿔_저장한다() {
        // 10/30 측정: 상한 5,000(만원)과 43,056,240(원)이 섞여 있었다 (D-016)
        jdbc.update("UPDATE policy_raw SET raw_json = JSON_SET(raw_json, '$.earnCndSeCd', '0043002', "
                + "'$.earnMinAmt', '0', '$.earnMaxAmt', '43056240') WHERE policy_no = 'T-N-IN'");
        jdbc.update("UPDATE policy_raw SET raw_json = JSON_SET(raw_json, '$.earnCndSeCd', '0043002', "
                + "'$.earnMaxAmt', '5000') WHERE policy_no = 'T-N-MULTI'");

        normalizer.normalize();

        long won = jdbc.queryForObject("SELECT earn_max_amt FROM policy WHERE policy_no = 'T-N-IN'", Long.class);
        long manwon = jdbc.queryForObject("SELECT earn_max_amt FROM policy WHERE policy_no = 'T-N-MULTI'", Long.class);
        assertEquals(4306L, won, "원 단위 → 만원 (올림)");
        assertEquals(5000L, manwon, "만원 단위는 그대로");
    }

    @Test
    void 마감된_정책도_적재한다_마감은_매칭에서_거른다() {
        normalizer.normalize();

        assertTrue(active("T-N-EXPIRED"));
    }

    // ---------- 비활성 ----------

    @Test
    void 규칙에서_빠지면_지우지_않고_비활성으로_바꾼다() {
        normalizer.normalize();
        long id = idOf("T-N-IN");

        // API 에서 사라짐: 이번 수집에서 보이지 않아 fetched_at 이 옛 값에 머문다
        jdbc.update("UPDATE policy_raw SET fetched_at = ? WHERE policy_no = 'T-N-IN'", OLDER);
        // 승인 취소
        jdbc.update("UPDATE policy_raw SET raw_json = JSON_SET(raw_json, '$.plcyAprvSttsCd', ?) "
                + "WHERE policy_no = 'T-N-MULTI'", NOT_APPROVED);

        NormalizeResult result = normalizer.normalize();

        assertFalse(active("T-N-IN"));
        assertFalse(active("T-N-MULTI"));
        assertEquals(id, idOf("T-N-IN"), "행은 지워지지 않고 id 도 그대로다");
        assertEquals(2, result.deactivated());
    }

    @Test
    void 다시_규칙에_들면_같은_id로_활성으로_돌아온다() {
        normalizer.normalize();
        long id = idOf("T-N-IN");

        jdbc.update("UPDATE policy_raw SET fetched_at = ? WHERE policy_no = 'T-N-IN'", OLDER);
        normalizer.normalize();
        assertFalse(active("T-N-IN"));

        jdbc.update("UPDATE policy_raw SET fetched_at = ? WHERE policy_no = 'T-N-IN'", LATEST);
        normalizer.normalize();

        assertTrue(active("T-N-IN"));
        assertEquals(id, idOf("T-N-IN"));
    }

    // ---------- 지역 (D-027) ----------

    @Test
    void 지역_코드를_시도로_줄여_한_번씩_저장한다() {
        normalizer.normalize();

        // setUp 의 지역은 99001,99002 — 같은 시도 두 코드가 "99" 한 행이 된다
        assertEquals(List.of("99"), sidos("T-N-IN"));
    }

    @Test
    void 지역이_바뀌면_시도도_같이_바뀐다() {
        normalizer.normalize();
        jdbc.update("UPDATE policy_raw SET raw_json = JSON_SET(raw_json, '$.zipCd', '98001') WHERE policy_no = 'T-N-IN'");

        normalizer.normalize();

        assertEquals(List.of("98"), sidos("T-N-IN"), "예전 시도(99)가 남으면 다른 지역 사용자에게 잘못 보인다");
    }

    // ---------- 멱등성 · 안전장치 ----------

    @Test
    void 두_번_실행해도_결과가_같다() {
        normalizer.normalize();
        List<Map<String, Object>> first = snapshot();

        NormalizeResult second = normalizer.normalize();

        assertEquals(first, snapshot(), "값뿐 아니라 updated_at 도 그대로여야 한다(바뀐 행이 없음)");
        assertEquals(0, second.deactivated());
    }

    @Test
    void 선정이_0건이면_비활성_처리하지_않고_멈춘다() {
        normalizer.normalize();
        jdbc.update("DELETE FROM policy_raw");   // 수집이 비었거나 깨진 상황

        assertThrows(IllegalStateException.class, normalizer::normalize);
        assertTrue(active("T-N-IN"), "멈췄으므로 기존 활성 정책은 그대로");
    }

    // ---------- 대량 변경 감지 (D-019 "12/8 추가") ----------

    @Test
    void 비활성이_상한을_넘으면_반영하지_않고_멈춘다() {
        // 수집은 성공했는데 원본에서 정책이 대량으로 빠진 상황. 이번 원본에 없는 활성 정책이 상한(50건)보다 1건 많다
        activeMissingFromRaw(MassDeactivationGuard.MIN_LIMIT + 1);

        MassDeactivationException e = assertThrows(MassDeactivationException.class, normalizer::normalize);

        assertEquals(51, e.toDeactivate());
        assertEquals(51, e.activeBefore(), "기준은 정규화 전 활성 건수");
        assertEquals(51, countActive("T-N-OLD-%"), "멈췄으므로 하나도 비활성하지 않았다");
    }

    @Test
    void 비활성이_상한과_같으면_반영한다() {
        activeMissingFromRaw(MassDeactivationGuard.MIN_LIMIT);

        NormalizeResult result = normalizer.normalize();

        assertEquals(50, result.deactivated());
        assertEquals(0, countActive("T-N-OLD-%"));
        assertTrue(active("T-N-IN"));
    }

    @Test
    void 강제_반영하면_상한을_넘어도_반영한다() {
        // 사람이 원본 사이트에서 정책이 실제로 사라진 것을 확인한 뒤 관리 API(force=true)로 부르는 경로
        activeMissingFromRaw(MassDeactivationGuard.MIN_LIMIT + 1);

        NormalizeResult result = normalizer.normalizeAllowingMassDeactivation();

        assertEquals(51, result.deactivated());
        assertEquals(0, countActive("T-N-OLD-%"));
        assertTrue(active("T-N-IN"));
    }

    @Test
    void 다른_출처의_활성_정책은_상한_계산에_넣지_않는다() {
        // K-Startup 활성 100건이 있어도 온통청년 정규화의 활성 건수 · 비활성 예정 건수에 섞이지 않는다
        for (int i = 0; i < 100; i++) {
            jdbc.update("INSERT INTO policy (source, policy_no, title) VALUES ('kstartup', ?, '창업 공고')", "T-N-KS-" + i);
        }
        activeMissingFromRaw(MassDeactivationGuard.MIN_LIMIT);

        NormalizeResult result = normalizer.normalize();

        assertEquals(50, result.deactivated());
        assertEquals(100, jdbc.queryForObject(
                "SELECT COUNT(*) FROM policy WHERE source = 'kstartup' AND active = TRUE AND policy_no LIKE 'T-N-KS-%'",
                Integer.class));
    }

    @Test
    void 마감일이_지난_정책은_한꺼번에_빠져도_상한에_세지_않는다() {
        // 12/16: 마감일이 지나 원본에서 빠진 것은 정상이다. 마감 전에 사라진 것만 상한에 센다(D-019 "12/16 추가")
        activeMissingFromRaw(MassDeactivationGuard.MIN_LIMIT + 1, dbToday().minusDays(1));

        NormalizeResult result = normalizer.normalize();

        assertEquals(51, result.deactivated(), "비활성은 그대로 한다");
        assertEquals(0, countActive("T-N-OLD-%"));
    }

    @Test
    void 오늘이_마감인_정책은_상한에_센다() {
        // 오늘까지 신청할 수 있는 정책이 사라졌다면 정상 마감이 아니다
        activeMissingFromRaw(MassDeactivationGuard.MIN_LIMIT + 1, dbToday());

        MassDeactivationException e = assertThrows(MassDeactivationException.class, normalizer::normalize);

        assertEquals(51, e.toDeactivate());
    }

    // ---------- 수집 기록 기준 (D-017) ----------

    @Test
    void 실패한_수집이_있어도_마지막_성공_수집_기준으로_고른다() {
        // 10/30 사고 재현: 성공 수집 뒤에 앞부분만 갱신하고 실패한 수집이 있다.
        // 예전 기준(가장 최근 fetched_at)이었다면 T-N-IN 만 선정되고 나머지는 모두 비활성됐다.
        normalizer.normalize();
        run(FAILED_AT, "FAILED");
        jdbc.update("UPDATE policy_raw SET fetched_at = ? WHERE policy_no = 'T-N-IN'", FAILED_AT);

        NormalizeResult result = normalizer.normalize();

        assertTrue(active("T-N-IN"), "실패한 수집에서 본 정책도 존재가 확인된 것");
        assertTrue(active("T-N-MULTI"), "실패한 수집에서 못 봤어도 성공 수집에서 본 정책");
        assertTrue(active("T-N-EXPIRED"));
        assertEquals(0, result.deactivated());
    }

    @Test
    void 성공한_수집이_없으면_정규화하지_않는다() {
        normalizer.normalize();
        jdbc.update("DELETE FROM collect_run");

        assertThrows(IllegalStateException.class, normalizer::normalize);
        assertTrue(active("T-N-IN"), "멈췄으므로 기존 활성 정책은 그대로");
    }

    // ---------- 출처 (D-029) ----------

    @Test
    void 다른_출처의_정책은_선정_목록에_없어도_비활성하지_않는다() {
        // 온통청년 정규화는 온통청년 행만 비활성한다. 아니면 K-Startup 공고가 매일 04:10 에 전부 꺼진다
        jdbc.update("INSERT INTO policy (source, policy_no, title) VALUES ('kstartup', 'T-N-KS', '창업 공고')");

        normalizer.normalize();

        assertTrue(Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT active FROM policy WHERE source = 'kstartup' AND policy_no = 'T-N-KS'", Boolean.class)));
        assertTrue(active("T-N-IN"));
    }

    @Test
    void 다른_출처의_수집_성공은_선정_기준으로_쓰지_않는다() {
        // 온통청년 성공(LATEST)보다 뒤에 K-Startup 수집이 성공했다. 출처를 가리지 않고 "마지막 성공"을 찾으면
        // 온통청년 원본이 모두 그보다 이전이라 0건 선정 → 정규화가 멈춘다(그대로 두었다면 매일 갱신이 실패했을 것)
        run("kstartup", FAILED_AT, "SUCCESS");

        NormalizeResult result = normalizer.normalize();

        assertTrue(active("T-N-IN"));
        assertTrue(active("T-N-MULTI"));
        assertTrue(result.policies() >= 4, "온통청년의 마지막 성공(LATEST) 이후 원본이 선정된다");
    }

    @Test
    void 같은_번호라도_출처가_다르면_다른_행이다() {
        // 유니크 키가 (source, policy_no). 다른 출처의 같은 번호를 덮어쓰지 않는다
        jdbc.update("INSERT INTO policy (source, policy_no, title) VALUES ('kstartup', 'T-N-IN', '다른 출처')");

        normalizer.normalize();

        assertEquals("T-N-IN", jdbc.queryForObject(
                "SELECT title FROM policy WHERE source = 'youth' AND policy_no = 'T-N-IN'", String.class));
        assertEquals("다른 출처", jdbc.queryForObject(
                "SELECT title FROM policy WHERE source = 'kstartup' AND policy_no = 'T-N-IN'", String.class));
    }

    // ---------- 실패 격리 (D-019) ----------

    @Test
    void 값이_칸보다_긴_정책_하나는_건너뛰고_나머지는_정규화한다() {
        // 10/30 사고: ref_url 하나가 칸보다 길어 3,763건 전체 정규화가 멈췄다
        rawWithLongUrl("T-N-LONG");

        NormalizeResult result = normalizer.normalize();

        assertEquals(1, result.failed());
        assertFalse(exists("T-N-LONG"), "넣지 못한 정책은 남지 않는다");
        assertTrue(active("T-N-IN"), "나머지는 정상");
        assertTrue(active("T-N-MULTI"));
    }

    @Test
    void 실패가_허용치를_넘으면_전체를_되돌린다() {
        // 많이 실패하면 개별 데이터가 아니라 구조 문제다(칸 크기, 설정 등)
        normalizer.normalize();
        for (int i = 0; i <= PolicyNormalizer.MIN_FAILURE_LIMIT; i++) {
            rawWithLongUrl("T-N-LONG-" + i);
        }

        assertThrows(IllegalStateException.class, normalizer::normalize);
        assertTrue(active("T-N-IN"), "되돌리므로 기존 활성 정책은 그대로");
    }

    // ---------- 도우미 ----------

    /** ref_url 칸(2,048자)보다 긴 참고 링크를 가진 원본 */
    private void rawWithLongUrl(String no) {
        raw(no, APPROVED, HOUSING, LATEST, null);
        jdbc.update("UPDATE policy_raw SET raw_json = JSON_SET(raw_json, '$.refUrlAddr1', ?) WHERE policy_no = ?",
                "https://example.com/" + "a".repeat(3000), no);
    }

    /** 이번 원본에는 없고 지금 활성인 온통청년 정책을 n건 만든다. 정규화가 이것들을 비활성하려 한다 */
    private void activeMissingFromRaw(int n) {
        for (int i = 0; i < n; i++) {
            jdbc.update("INSERT INTO policy (source, policy_no, title) VALUES ('youth', ?, '이번 원본에 없는 정책')",
                    "T-N-OLD-" + i);
        }
    }

    /** DB 기준 오늘. 상한 쿼리가 DB 의 CURDATE() 로 비교하므로 JVM 날짜가 아니라 이것을 쓴다(CI 는 UTC, 로컬은 +09:00) */
    private java.time.LocalDate dbToday() {
        return jdbc.queryForObject("SELECT CURDATE()", java.sql.Date.class).toLocalDate();
    }

    /** 마감일이 있는 정책 n건이 이번 원본에 없다 */
    private void activeMissingFromRaw(int n, java.time.LocalDate applyEnd) {
        for (int i = 0; i < n; i++) {
            jdbc.update("INSERT INTO policy (source, policy_no, title, apply_end_date) VALUES ('youth', ?, '이번 원본에 없는 정책', ?)",
                    "T-N-OLD-" + i, java.sql.Date.valueOf(applyEnd));
        }
    }

    private int countActive(String policyNoPattern) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM policy WHERE source = 'youth' AND active = TRUE AND policy_no LIKE ?",
                Integer.class, policyNoPattern);
    }

    private void run(String startedAt, String status) {
        run("youth", startedAt, status);
    }

    private void run(String source, String startedAt, String status) {
        jdbc.update("INSERT INTO collect_run (source, started_at, finished_at, status) VALUES (?, ?, ?, ?)",
                source, startedAt, startedAt, status);
    }

    private void raw(String no, String status, String mediumCategory, String fetchedAt, String period) {
        String json = """
                {"plcyNo":"%s","plcyNm":"%s","plcyAprvSttsCd":"%s","mclsfNm":"%s",
                 "sprtTrgtAgeLmtYn":"Y","sprtTrgtMinAge":"0","sprtTrgtMaxAge":"0",
                 "earnCndSeCd":"0043001","zipCd":"99001,99002","jobCd":"0013010"%s}
                """.formatted(no, no, status, mediumCategory,
                period == null ? "" : ",\"aplyYmd\":\"" + period + "\"");
        jdbc.update("INSERT INTO policy_raw (source, policy_no, raw_json, fetched_at) VALUES ('youth', ?, ?, ?)",
                no, json, fetchedAt);
    }

    private boolean active(String no) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject("SELECT active FROM policy WHERE source = 'youth' AND policy_no = ?",
                        Boolean.class, no));
    }

    private boolean exists(String no) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM policy WHERE source = 'youth' AND policy_no = ?)", Boolean.class, no));
    }

    private List<String> chips(String no) {
        return jdbc.queryForList("""
                SELECT pc.category_code FROM policy_category pc JOIN policy p ON p.id = pc.policy_id
                WHERE p.source = 'youth' AND p.policy_no = ? ORDER BY pc.category_code
                """, String.class, no);
    }

    private List<String> sidos(String no) {
        return jdbc.queryForList("""
                SELECT ps.sido FROM policy_sido ps JOIN policy p ON p.id = ps.policy_id
                WHERE p.source = 'youth' AND p.policy_no = ? ORDER BY ps.sido
                """, String.class, no);
    }

    private long idOf(String no) {
        return jdbc.queryForObject("SELECT id FROM policy WHERE source = 'youth' AND policy_no = ?", Long.class, no);
    }

    private List<Map<String, Object>> snapshot() {
        return jdbc.queryForList("""
                SELECT p.policy_no, p.id, p.active, p.updated_at,
                       (SELECT COUNT(*) FROM policy_region pr WHERE pr.policy_id = p.id) AS regions,
                       (SELECT COUNT(*) FROM policy_sido ps WHERE ps.policy_id = p.id) AS sidos,
                       (SELECT COUNT(*) FROM policy_job pj WHERE pj.policy_id = p.id) AS jobs,
                       (SELECT COUNT(*) FROM policy_category pc WHERE pc.policy_id = p.id) AS categories
                FROM policy p
                WHERE p.source = 'youth' AND p.policy_no LIKE 'T-N-%'
                ORDER BY p.policy_no
                """);
    }
}
