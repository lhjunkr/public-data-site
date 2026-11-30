package kr.hojun.policymatch.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * 매칭 SQL 경계값 테스트. 실제 MySQL 에 시험용 정책을 넣고 SQL 을 돌린다.
 *
 * - @Transactional: 테스트가 끝나면 넣은 데이터가 전부 롤백된다. 로컬 DB 의 실제 데이터를 건드리지 않는다.
 * - 시험용 시도 코드 "99" 를 쓴다. 실제로는 없는 코드라 실제 정책이 결과에 섞이지 않는다.
 * - 날짜는 Java 의 오늘이 아니라 DB 의 CURDATE() 기준으로 넣는다.
 *   SQL 이 CURDATE() 로 비교하므로, 앱과 DB 의 시간대가 달라도(자정 전후) 테스트가 흔들리지 않는다.
 */
@SpringBootTest
@Transactional
class PolicyMatchRepositoryTest {

    private static final String SIDO = "99";

    @Autowired JdbcTemplate jdbc;
    @Autowired PolicyMatchRepository repository;

    @BeforeEach
    void setUp() {
        jdbc.update("INSERT INTO region (code, sido, name) VALUES "
                + "('99001','99','시험구1'), ('99002','99','시험구2'), ('98001','98','다른시')");

        //          정책번호           나이제한 min max  소득코드    하한   상한    마감(오늘+n일)  연결 지역
        insert("T-AGE-19-39",    "N", 19, 39, "0043001", 0L,   0L,    null,  "99001", "99002");
        insert("T-NO-AGE-LIMIT", "Y", 0,  0,  "0043001", 0L,   0L,    null,  "99001");
        insert("T-END-TODAY",    "Y", 0,  0,  "0043001", 0L,   0L,    0,     "99001");
        insert("T-END-YESTERDAY","Y", 0,  0,  "0043001", 0L,   0L,    -1,    "99001");
        insert("T-INCOME-5000",  "Y", 0,  0,  "0043002", null, 5000L, null,  "99001");
        insert("T-INCOME-ETC",   "Y", 0,  0,  "0043003", 0L,   0L,    null,  "99001");
        insert("T-INCOME-NULL",  "Y", 0,  0,  null,      null, null,  null,  "99001");
        insert("T-OTHER-SIDO",   "Y", 0,  0,  "0043001", 0L,   0L,    null,  "98001");
        // D-015 · D-016 (10/30 전체 데이터 측정에서 나온 경우들)
        insert("T-N-ZERO",       "N", 0,  0,  "0043001", 0L,   0L,    null,  "99001");
        insert("T-Y-19-34",      "Y", 19, 34, "0043001", 0L,   0L,    null,  "99001");
        insert("T-18-UP",        "N", 18, 0,  "0043001", 0L,   0L,    null,  "99001");
        insert("T-AGE-NULL",     "Y", null, null, "0043001", 0L, 0L,  null,  "99001");
        insert("T-AGE-FLIP",     "N", 39, 19, "0043001", 0L,   0L,    null,  "99001");
        insert("T-INCOME-NOAMT", "Y", 0,  0,  "0043002", 0L,   0L,    null,  "99001");
        insert("T-INCOME-MIN",   "Y", 0,  0,  "0043002", 4000L, 6000L, null, "99001");
    }

    // ---------- 나이 ----------

    @Test
    void 나이_하한과_상한은_포함하고_바깥은_제외한다() {
        assertFalse(titles(18, null).contains("T-AGE-19-39"));
        assertTrue(titles(19, null).contains("T-AGE-19-39"));
        assertTrue(titles(39, null).contains("T-AGE-19-39"));
        assertFalse(titles(40, null).contains("T-AGE-19-39"));
    }

    @Test
    void 나이_0_0은_표시값과_상관없이_어떤_나이든_포함한다() {
        // 9/25 규칙은 Y 만 나이 무관으로 봤다. N + 0/0 은 0세가 아니면 절대 나오지 않았다(10/30 측정 16건)
        for (int age : new int[] {0, 25, 120}) {
            Set<String> result = titles(age, null);
            assertTrue(result.contains("T-NO-AGE-LIMIT"), "Y 0/0, " + age + "세");
            assertTrue(result.contains("T-N-ZERO"), "N 0/0, " + age + "세");
        }
    }

    @Test
    void Y여도_나이_범위가_있으면_범위로_비교한다() {
        // 10/30 측정: Y 306건 중 156건이 범위를 가졌고, 원문에도 같은 나이가 적혀 있었다
        assertFalse(titles(18, null).contains("T-Y-19-34"));
        assertTrue(titles(19, null).contains("T-Y-19-34"));
        assertTrue(titles(34, null).contains("T-Y-19-34"));
        assertFalse(titles(35, null).contains("T-Y-19-34"));
    }

    @Test
    void 최대_0은_상한_없음이다() {
        // 원문 예: "만 18세가 되어 보호가 종료된 아동" → 18세 이상
        assertFalse(titles(17, null).contains("T-18-UP"));
        assertTrue(titles(18, null).contains("T-18-UP"));
        assertTrue(titles(120, null).contains("T-18-UP"));
    }

    @Test
    void 나이를_판단할_수_없으면_포함한다() {
        // 값이 없거나 최소 > 최대로 뒤집힌 경우 — 빼면 받을 수 있는 정책을 놓친다(D-001)
        Set<String> result = titles(25, null);
        assertTrue(result.contains("T-AGE-NULL"));
        assertTrue(result.contains("T-AGE-FLIP"));
    }

    // ---------- 마감 ----------

    @Test
    void 마감일_당일은_포함하고_어제는_제외한다() {
        Set<String> result = titles(25, null);
        assertTrue(result.contains("T-END-TODAY"));
        assertFalse(result.contains("T-END-YESTERDAY"));
        assertTrue(result.contains("T-NO-AGE-LIMIT"), "마감일이 없는(상시) 정책은 포함");
    }

    // ---------- 소득 3-state ----------

    @Test
    void 소득_상한은_포함하고_넘으면_미충족() {
        assertEquals(IncomeStatus.MET,     statusOf("T-INCOME-5000", 0L));
        assertEquals(IncomeStatus.MET,     statusOf("T-INCOME-5000", 5000L));
        assertEquals(IncomeStatus.NOT_MET, statusOf("T-INCOME-5000", 5001L));
    }

    @Test
    void 소득을_입력하지_않으면_금액비교_정책은_판단불가() {
        assertEquals(IncomeStatus.UNKNOWN, statusOf("T-INCOME-5000", null));
    }

    @Test
    void 소득코드별_라벨() {
        assertEquals(IncomeStatus.MET,     statusOf("T-NO-AGE-LIMIT", 3000L));  // 0043001 무관
        assertEquals(IncomeStatus.UNKNOWN, statusOf("T-INCOME-ETC", 3000L));    // 0043003 기타
        assertEquals(IncomeStatus.UNKNOWN, statusOf("T-INCOME-NULL", 3000L));   // 코드 없음
    }

    @Test
    void 금액비교인데_상한이_없으면_판단불가() {
        // 10/30 측정: 상한 0 인 정책이 예전에는 모두에게 "미충족"이었다
        assertEquals(IncomeStatus.UNKNOWN, statusOf("T-INCOME-NOAMT", 0L));
        assertEquals(IncomeStatus.UNKNOWN, statusOf("T-INCOME-NOAMT", 3000L));
    }

    @Test
    void 금액비교에_하한이_있으면_상한_이하는_판단불가_넘으면_미충족() {
        // 하한 칸에 다른 대상의 기준이 들어간 사례(청년 4,000 / 신혼부부 6,000) — 상한 이하는 판단할 수 없다
        assertEquals(IncomeStatus.UNKNOWN, statusOf("T-INCOME-MIN", 3000L));
        assertEquals(IncomeStatus.UNKNOWN, statusOf("T-INCOME-MIN", 6000L));
        assertEquals(IncomeStatus.NOT_MET, statusOf("T-INCOME-MIN", 6001L));
    }

    @Test
    void 기타_소득조건은_원문을_함께_준다() {
        assertNotNull(find("T-INCOME-ETC", null).incomeNote());
    }

    // ---------- 확인 필요 (D-003 · D-027: SQL 에서 계산) ----------

    @Test
    void 추가_자격_원문이_있으면_확인_필요() {
        insert("T-EXTRA", "Y", 0, 0, "0043001", 0L, 0L, null, "99001");
        jdbc.update("UPDATE policy SET extra_qualification = '거주 기간 1년 이상' WHERE policy_no = 'T-EXTRA'");

        assertTrue(find("T-EXTRA", null).needsCheck());
    }

    @Test
    void 추가_자격_원문이_없으면_확인_불필요() {
        // insert 도우미는 extra_qualification 을 넣지 않는다 → NULL
        assertFalse(find("T-NO-AGE-LIMIT", null).needsCheck());
    }

    @Test
    void 추가_자격_원문이_공백뿐이면_확인_불필요() {
        insert("T-EXTRA-BLANK", "Y", 0, 0, "0043001", 0L, 0L, null, "99001");
        jdbc.update("UPDATE policy SET extra_qualification = '   ' WHERE policy_no = 'T-EXTRA-BLANK'");

        assertFalse(find("T-EXTRA-BLANK", null).needsCheck());
    }

    // ---------- 지역 ----------

    @Test
    void 다른_시도의_정책은_제외한다() {
        assertFalse(titles(25, null).contains("T-OTHER-SIDO"));
    }

    @Test
    void 같은_시도의_구가_여러개여도_한번만_나온다() {
        // JOIN 이었다면 2줄, EXISTS 라서 1줄
        long count = repository.match(25, SIDO, null, null).stream()
                .filter(p -> p.title().equals("T-AGE-19-39"))
                .count();
        assertEquals(1, count);
    }

    // ---------- 활성 여부 (D-014) ----------

    @Test
    void 비활성_정책은_다른_조건이_맞아도_제외한다() {
        insert("T-INACTIVE", "Y", 0, 0, "0043001", 0L, 0L, null, "99001");
        assertTrue(titles(25, null).contains("T-INACTIVE"), "활성일 때는 나온다");

        jdbc.update("UPDATE policy SET active = FALSE WHERE policy_no = 'T-INACTIVE'");

        assertFalse(titles(25, null).contains("T-INACTIVE"));
    }

    // ---------- 분류 (D-018) ----------

    @Test
    void 열린_칩이_하나도_없는_정책은_제외한다() {
        // 닫힌 탭(open: false)의 칩이나 묶음표에서 빠진 칩만 가진 경우. 10/30 부터 모든 탭이 열려 있어 가상의 코드로 시험한다
        insert("T-CLOSED-ONLY", "Y", 0, 0, "0043001", 0L, 0L, null, "99001");
        setChips("T-CLOSED-ONLY", "closed.example");

        assertFalse(titles(25, null).contains("T-CLOSED-ONLY"));
    }

    @Test
    void 일자리_탭이_열려_일자리_칩만_가진_정책도_나온다() {
        // D-021: 취업 상태 조건과 함께 일자리 탭을 열었다
        insert("T-JOBS-ONLY", "Y", 0, 0, "0043001", 0L, 0L, null, "99001");
        setChips("T-JOBS-ONLY", "jobs.employment");

        assertEquals(List.of("jobs.employment"), find("T-JOBS-ONLY", null).categories());
    }

    @Test
    void 분류가_없는_정책은_제외한다() {
        insert("T-NO-CHIP", "Y", 0, 0, "0043001", 0L, 0L, null, "99001");
        setChips("T-NO-CHIP");

        assertFalse(titles(25, null).contains("T-NO-CHIP"));
    }

    @Test
    void 열린_칩과_닫힌_칩을_함께_가지면_나오고_열린_칩만_붙는다() {
        insert("T-MIXED", "Y", 0, 0, "0043001", 0L, 0L, null, "99001");
        setChips("T-MIXED", "closed.example", "education.skills", "housing.rent");

        assertEquals(List.of("education.skills", "housing.rent"), find("T-MIXED", null).categories());
    }

    // ---------- 취업 상태 (D-021) ----------

    @Test
    void 취업_상태를_고르지_않으면_거르지_않는다() {
        insertWithJobs("T-JOB-EMPLOYED", "0013001");
        insertWithJobs("T-JOB-ANY", "0013010");

        Set<String> result = titlesFor(null);
        assertTrue(result.contains("T-JOB-EMPLOYED"));
        assertTrue(result.contains("T-JOB-ANY"));
    }

    @Test
    void 고른_상태나_제한없음이_붙은_정책만_나온다() {
        insertWithJobs("T-JOB-UNEMPLOYED", "0013003");
        insertWithJobs("T-JOB-EMPLOYED", "0013001");
        insertWithJobs("T-JOB-ANY", "0013010");

        Set<String> result = titlesFor("0013003");   // 미취업자
        assertTrue(result.contains("T-JOB-UNEMPLOYED"));
        assertTrue(result.contains("T-JOB-ANY"), "제한없음은 누구에게나 나온다");
        assertFalse(result.contains("T-JOB-EMPLOYED"), "재직자 전용은 미취업자에게 나오지 않는다");
    }

    @Test
    void 여러_상태가_붙은_정책은_그중_하나만_맞아도_한번_나온다() {
        // 실제 예: K-Art 청년 창작자 지원 = 자영업자 · 프리랜서 · (예비)창업자 · 기타
        insertWithJobs("T-JOB-MULTI", "0013002", "0013004", "0013006", "0013009");

        assertEquals(1, repository.match(25, SIDO, null, "0013004").stream()
                .filter(p -> p.title().equals("T-JOB-MULTI")).count(), "프리랜서");
        assertTrue(titlesFor("0013006").contains("T-JOB-MULTI"), "(예비)창업자");
        assertFalse(titlesFor("0013001").contains("T-JOB-MULTI"), "재직자");
    }

    // ---------- 상세 조회 (D-027) ----------

    @Test
    void 상세_조회는_지원_내용을_준다() {
        insert("T-DETAIL", "Y", 0, 0, "0043001", 0L, 0L, null, "99001");
        jdbc.update("UPDATE policy SET support_content = '월 20만 원 지원' WHERE policy_no = 'T-DETAIL'");

        PolicyDetail detail = repository.findDetail(idOf("T-DETAIL")).orElseThrow();
        assertEquals("T-DETAIL", detail.title());
        assertEquals("월 20만 원 지원", detail.supportContent());
    }

    @Test
    void 비활성_정책은_상세_조회에도_나오지_않는다() {
        insert("T-DETAIL-OFF", "Y", 0, 0, "0043001", 0L, 0L, null, "99001");
        jdbc.update("UPDATE policy SET active = FALSE WHERE policy_no = 'T-DETAIL-OFF'");

        assertTrue(repository.findDetail(idOf("T-DETAIL-OFF")).isEmpty());
    }

    @Test
    void 없는_id는_빈_결과() {
        // id 는 1 부터 자동으로 늘어나므로 0 번 정책은 없다
        assertTrue(repository.findDetail(0).isEmpty());
    }

    // ---------- 정렬 · 배지 (12/20, D-033) ----------

    @Test
    void 마감일과_접수_시작일을_날짜로_준다() {
        LocalDate today = jdbc.queryForObject("SELECT CURDATE()", LocalDate.class);
        insert("T-UPCOMING", "Y", 0, 0, "0043001", 0L, 0L, 10, "99001");
        jdbc.update("UPDATE policy SET apply_start_date = DATE_ADD(CURDATE(), INTERVAL 3 DAY) WHERE policy_no = 'T-UPCOMING'");

        assertEquals(today, find("T-END-TODAY", null).applyEndDate());
        assertEquals(today.plusDays(3), find("T-UPCOMING", null).applyStartDate(), "접수 시작 전 → 화면은 '접수 예정'");
        assertEquals(today.plusDays(10), find("T-UPCOMING", null).applyEndDate());
        assertNull(find("T-NO-AGE-LIMIT", null).applyEndDate(), "마감일이 없으면 null → 화면은 '상시'");
    }

    @Test
    void 나이_무관은_매칭과_같은_규칙으로_정한다() {
        // D-015: 최소 · 최대가 모두 0 또는 없음이면 경계가 없다. age_limit_yn(Y/N)은 보지 않는다
        assertTrue(find("T-NO-AGE-LIMIT", null).ageFree(), "Y 0/0");
        assertTrue(find("T-N-ZERO", null).ageFree(), "N 0/0");
        assertTrue(find("T-AGE-NULL", null).ageFree(), "값 없음");
        assertFalse(find("T-AGE-19-39", null).ageFree(), "19 ~ 39세");
        assertFalse(find("T-18-UP", null).ageFree(), "18세 이상");
        assertFalse(find("T-AGE-FLIP", null).ageFree(), "뒤집힌 값은 판단할 수 없을 뿐 나이 무관이 아니다");
    }

    @Test
    void 나이_칸이_없는_출처는_비어_있어도_나이_무관이_아니다() {
        insert("T-ALIO-AGE", "Y", null, null, "0043001", 0L, 0L, null, "99001");
        insert("T-KSTARTUP-AGE", "N", null, null, "0043001", 0L, 0L, null, "99001");
        jdbc.update("UPDATE policy SET source = 'alio' WHERE policy_no = 'T-ALIO-AGE'");
        jdbc.update("UPDATE policy SET source = 'kstartup' WHERE policy_no = 'T-KSTARTUP-AGE'");

        assertFalse(find("T-ALIO-AGE", null).ageFree(), "잡알리오는 원본에 나이 칸이 없다 → 비어 있는 것은 '모름'");
        assertTrue(find("T-KSTARTUP-AGE", null).ageFree(), "K-Startup 세 구간 모두 → 나이 무관 (KstartupAge)");
    }

    @Test
    void 마감일이_없는데_원본이_마감이면_빼지_않고_신청기간_확인으로_표시한다() {
        insert("T-PERIOD-CLOSED", "Y", 0, 0, "0043001", 0L, 0L, null, "99001");
        insert("T-PERIOD-ALWAYS", "Y", 0, 0, "0043001", 0L, 0L, null, "99001");
        insert("T-PERIOD-DATED", "Y", 0, 0, "0043001", 0L, 0L, 10, "99001");
        jdbc.update("UPDATE policy SET apply_period_cd = '0057003' WHERE policy_no IN ('T-PERIOD-CLOSED', 'T-PERIOD-DATED')");
        jdbc.update("UPDATE policy SET apply_period_cd = '0057002' WHERE policy_no = 'T-PERIOD-ALWAYS'");

        assertTrue(find("T-PERIOD-CLOSED", null).periodNeedsCheck(), "결과에 남고(find 가 찾음) 표시만 한다");
        assertFalse(find("T-PERIOD-ALWAYS", null).periodNeedsCheck(), "상시(0057002)");
        assertFalse(find("T-PERIOD-DATED", null).periodNeedsCheck(), "마감일이 있으면 날짜를 따른다");
        assertFalse(find("T-NO-AGE-LIMIT", null).periodNeedsCheck(), "코드가 없으면(다른 출처 · 정규화 전) 지금처럼 상시");
    }

    @Test
    void 조회수가_많은_순이고_같으면_마감이_가까운_순_상시와_조회수_없는_공고는_뒤() {
        insert("T-SORT-D10", "Y", 0, 0, "0043001", 0L, 0L, 10, "99001");
        insert("T-SORT-D3", "Y", 0, 0, "0043001", 0L, 0L, 3, "99001");
        insert("T-SORT-ANYTIME", "Y", 0, 0, "0043001", 0L, 0L, null, "99001");
        insert("T-SORT-HOT", "Y", 0, 0, "0043001", 0L, 0L, 30, "99001");
        insert("T-SORT-NOVIEW", "Y", 0, 0, "0043001", 0L, 0L, 1, "99001");
        jdbc.update("UPDATE policy SET view_count = 100 WHERE policy_no = 'T-SORT-HOT'");
        jdbc.update("UPDATE policy SET view_count = NULL, source = 'alio' WHERE policy_no = 'T-SORT-NOVIEW'");

        List<String> order = repository.match(25, SIDO, null, null).stream()
                .map(MatchedPolicy::title)
                .filter(t -> t.startsWith("T-SORT-"))
                .toList();
        assertEquals(List.of("T-SORT-HOT", "T-SORT-D3", "T-SORT-D10", "T-SORT-ANYTIME", "T-SORT-NOVIEW"), order);
    }

    // ---------- 도우미 ----------

    private void insert(String no, String ageLimitYn, Integer minAge, Integer maxAge,
                        String earnCd, Long earnMin, Long earnMax, Integer endOffsetDays,
                        String... regionCodes) {
        jdbc.update("""
                INSERT INTO policy (policy_no, title, age_limit_yn, min_age, max_age,
                                    earn_cnd_se_cd, earn_min_amt, earn_max_amt, earn_etc_cn,
                                    apply_end_date, view_count)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, '시험용 기타 소득조건 원문',
                        IF(? IS NULL, NULL, DATE_ADD(CURDATE(), INTERVAL ? DAY)), 0)
                """,
                no, no, ageLimitYn, minAge, maxAge, earnCd, earnMin, earnMax, endOffsetDays, endOffsetDays);
        Long id = jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = ?", Long.class, no);
        for (String code : regionCodes) {
            jdbc.update("INSERT INTO policy_region (policy_id, region_code) VALUES (?, ?)", id, code);
        }
        // D-027: 매칭은 policy_sido 를 본다. 정규화와 같은 규칙(코드 앞 두 자리)으로 채운다
        jdbc.update("""
                INSERT INTO policy_sido (policy_id, sido)
                SELECT DISTINCT policy_id, LEFT(region_code, 2) FROM policy_region WHERE policy_id = ?
                """, id);
        // D-018: 결과에 나오려면 열린 탭의 칩이 하나는 있어야 한다. 기본은 주거 > 전월세
        setChips(no, "housing.rent");
    }

    /** 나이 · 소득 · 마감 조건이 없는 정책을 넣고 취업 상태 코드를 붙인다 */
    private void insertWithJobs(String no, String... jobCodes) {
        insert(no, "Y", 0, 0, "0043001", 0L, 0L, null, "99001");
        Long id = jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = ?", Long.class, no);
        for (String code : jobCodes) {
            jdbc.update("INSERT INTO policy_job (policy_id, job_code) VALUES (?, ?)", id, code);
        }
    }

    /** 정책의 분류(칩)를 주어진 값으로 바꾼다. 아무것도 안 주면 분류 없음 */
    private void setChips(String no, String... chipCodes) {
        Long id = jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = ?", Long.class, no);
        jdbc.update("DELETE FROM policy_category WHERE policy_id = ?", id);
        for (String chip : chipCodes) {
            jdbc.update("INSERT INTO policy_category (policy_id, category_code) VALUES (?, ?)", id, chip);
        }
    }

    private Set<String> titles(int age, Long income) {
        return repository.match(age, SIDO, income, null).stream()
                .map(MatchedPolicy::title)
                .collect(Collectors.toSet());
    }

    private Set<String> titlesFor(String job) {
        return repository.match(25, SIDO, null, job).stream()
                .map(MatchedPolicy::title)
                .collect(Collectors.toSet());
    }

    private MatchedPolicy find(String title, Long income) {
        List<MatchedPolicy> all = repository.match(25, SIDO, income, null);
        return all.stream().filter(p -> p.title().equals(title)).findFirst()
                .orElseThrow(() -> new AssertionError(title + " 이(가) 결과에 없음"));
    }

    private IncomeStatus statusOf(String title, Long income) {
        return find(title, income).incomeStatus();
    }


    private long idOf(String no) {
        return jdbc.queryForObject("SELECT id FROM policy WHERE policy_no = ?", Long.class, no);
    }
}
