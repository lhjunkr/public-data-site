package kr.hojun.policymatch.normalize;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import kr.hojun.policymatch.category.CategoryCatalog;
import kr.hojun.policymatch.collect.Source;
import kr.hojun.policymatch.job.JobStatus;
import kr.hojun.policymatch.region.SidoNames;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 잡알리오 공공기관 채용공고 원본(policy_raw, source = alio)을 검색용 테이블로 옮긴다.
 *
 * [필드 매핑] docs/erd.md "소스별로 칸에 넣는 값"
 *  - 제목 recrutPbancTtl · 기관 instNm · 접수 시작/마감 pbancBgngYmd/pbancEndYmd (YYYYMMDD)
 *  - 고용형태 hireTypeNmLst(콤마로 여러 값) → 공공기관 채용 탭의 고용형태 칩(policy_category). 이름 → 칩 매핑은 묶음표(application.yml)
 *  - 채용 구분 recrutSeNm(신입 · 경력 · 신입+경력) → '신입'이 있으면 신입 가능 칩(recruit.entry)
 *  - 근무지 workRgnNmLst(콤마로 여러 값, 시도 약칭) → 시도 코드 합집합(policy_sido). 통합 전 이름(광주 · 전남)도 sido.regions 에 있다
 *  - 나이 · 소득: 원본에 칸이 없어 비운다. 취업 상태: 제한없음(0013010) 한 행
 *  - 지원 자격 aplyQlfcCn → extra_qualification('확인 필요' 뱃지. 실측: 547건 모두 있고 155건에 '만 NN세' 조건)
 *  - 고용형태 · 채용 구분 · 근무지 · 인원 · 학력 · 직무 · 대체인력 → support_content(화면 표시용)
 *  - 신청하기 = 잡알리오 공고 원문(recruitview.do?idx=번호), 참고 링크 = 기관 채용 페이지(srcUrl)
 *  - 전형 안내 글(scrnprcdrMthdExpln)은 싣지 않는다. 실측에서 담당자 이메일 28건 · 전화 30건이 섞여 있었다.
 *    전형 절차는 잡알리오 원문에서 본다(K-Startup · 마이홈의 연락처 칸을 싣지 않는 것과 같은 기준).
 *
 * [화면] 공공기관 채용 탭(application.yml)의 칩으로 결과에 나온다. 탭이 닫히면 이 공고들은 결과에서 빠진다.
 *
 * [다른 출처와 같은 공고] 합치지 않는다. 잡알리오는 공고 단위 원본이고, 지방공공기관과는 기관 이름이 겹치지 않는다(실측).
 * 같은 기관 · 같은 제목의 공고가 여러 번 올라온 경우(실측: 15묶음 51건)도 공고 번호가 다르면 다른 공고다.
 *
 * 선정 · 비활성 · 실패 격리 · 대량 변경 감지는 K-Startup 과 같은 규칙을 이 출처 안에서만 적용한다.
 * 수집 단계에서 이미 진행 중(ongoingYn = Y)인 공고만 받았다. 마감은 여기서 거르지 않고 매칭할 때 거른다.
 *
 * 배경: docs/decisions.md D-008 · D-014 · D-017 · D-018 · D-019 · D-029
 */
@Service
public class AlioNormalizer implements SourceNormalizer {

    private static final Logger log = LoggerFactory.getLogger(AlioNormalizer.class);
    private static final Source SOURCE = Source.ALIO;

    /** 실측에서 나온 고용형태 5종. 묶음표에서 하나라도 칩을 잃으면 앱이 뜨지 않게 한다. */
    static final List<String> KNOWN_HIRE_TYPES = List.of("정규직", "무기계약직", "비정규직", "청년인턴(체험형)", "청년인턴(채용형)");

    /**
     * 잡알리오 공고 원문 주소. idx 가 공고 번호(recrutPblntSn)다.
     * 외부 채용 사이트에 걸린 원문 주소의 idx(300903 · 303713 · 306665)가 공고 번호(30만 번대)와 같은 범위인 것을 보고,
     * 실제 공고 291587 을 브라우저로 열어 같은 공고임을 확인했다.
     */
    static final String DETAIL_URL = "https://job.alio.go.kr/recruitview.do?idx=";

    /**
     * 이 날 이후의 마감일은 "상시"로 본다. 실측에서 상시 모집 공고 1건의 마감일이 20501231(게시 2020-07-21)이었다.
     * 다른 '상시' 공고들은 1년 뒤 날짜(2027년)를 실제 마감으로 적어 두어 그대로 쓴다. 그래서 K-Startup 기준(2099)보다 앞당겼다.
     */
    static final LocalDate OPEN_ENDED_FROM = LocalDate.of(2050, 1, 1);
    private static final DateTimeFormatter YYYYMMDD = DateTimeFormatter.BASIC_ISO_DATE;

    /** 실패 허용 한도: 정책 단위 실패를 이만큼(또는 후보의 1%)까지는 건너뛰고, 넘으면 전체를 되돌린다. */
    static final int MIN_FAILURE_LIMIT = 10;

    private final PolicyStore store;
    private final SidoNames sidoNames;
    private final ObjectMapper objectMapper;
    private final CategoryCatalog categories;

    /**
     * 칩을 묶음표로 정하므로, 묶음표에서 칩이 사라지면 공고가 조용히 분류 없이 저장된다(탭을 열어도 안 보인다).
     * 그래서 앱이 뜰 때 신입 가능 칩과 고용형태 5종의 칩이 공공기관 채용 탭에 있는지 확인한다(RecruitChips).
     */
    public AlioNormalizer(PolicyStore store, SidoNames sidoNames, ObjectMapper objectMapper, CategoryCatalog categories) {
        RecruitChips.requireChips(categories, KNOWN_HIRE_TYPES, "잡알리오");
        this.store = store;
        this.sidoNames = sidoNames;
        this.objectMapper = objectMapper;
        this.categories = categories;
    }

    @Override
    public Source source() {
        return SOURCE;
    }

    @Override
    @Transactional
    public NormalizeResult normalize() {
        return run(false);
    }

    /** 같은 객체 안의 호출은 스프링 프록시를 거치지 않으므로, 외부에서 부르는 두 메서드 모두에 트랜잭션을 붙인다. */
    @Override
    @Transactional
    public NormalizeResult normalizeAllowingMassDeactivation() {
        return run(true);
    }

    private NormalizeResult run(boolean allowMassDeactivation) {
        long startedMs = System.currentTimeMillis();
        // 상한의 기준은 "이번 정규화 전" 활성 건수다. upsert 가 다시 나타난 공고를 활성으로 바꾸므로 먼저 센다
        int activeBefore = store.countActive(SOURCE);
        List<String> rawRows = store.rawSinceLastSuccess(SOURCE);
        log.info("잡알리오 정규화 후보 {}건", rawRows.size());

        int policies = 0, sidoLinks = 0, jobLinks = 0, categoryLinks = 0;
        int noRegion = 0, uncategorized = 0, skipped = 0;
        Set<String> unknownRegions = new TreeSet<>();
        Set<String> unknownHireTypes = new TreeSet<>();
        List<String> selectedNos = new ArrayList<>();
        List<String> failedNos = new ArrayList<>();

        for (String rawJson : rawRows) {
            JsonNode n = objectMapper.readTree(rawJson);
            String policyNo = text(n, "recrutPblntSn");
            if (policyNo == null || policyNo.isBlank()) {
                skipped++;
                continue;
            }

            Set<String> sidos = new LinkedHashSet<>();
            for (String region : split(text(n, "workRgnNmLst"))) {
                Set<String> codes = sidoNames.codesOf(region);
                if (codes.isEmpty()) {
                    unknownRegions.add(region);
                }
                sidos.addAll(codes);
            }
            if (sidos.isEmpty()) {
                // 근무지를 하나도 못 찾으면 어느 시도 검색에도 나오지 않는다. 설정(sido.regions)에 이름을 추가해야 한다
                noRegion++;
            }

            String hireTypes = text(n, "hireTypeNmLst");
            Set<String> chips = RecruitChips.hireTypeChips(categories, hireTypes);
            for (String name : split(hireTypes)) {
                if (RecruitChips.hireTypeChips(categories, name).isEmpty()) {
                    unknownHireTypes.add(name);
                }
            }
            if (RecruitChips.isEntryOpen(text(n, "recrutSeNm"))) {
                chips.add(RecruitChips.ENTRY_CHIP);
            }
            if (chips.isEmpty()) {
                // 칩이 없으면 탭을 열어도 결과에 나오지 않는다. 저장은 하고 건수를 로그에 남긴다
                uncategorized++;
            }

            int[] links;
            try {
                long policyId = store.upsert(SOURCE, toRow(n, policyNo));
                links = new int[] {
                        store.syncLinks("policy_sido", "sido", policyId, sidos),
                        store.syncLinks("policy_job", "job_code", policyId, Set.of(JobStatus.UNLIMITED_CODE)),
                        store.syncLinks("policy_category", "category_code", policyId, chips) };
            } catch (DataAccessException e) {
                // 한 공고가 실패해도 나머지는 계속한다. 실패한 공고는 선정 목록에 없으므로 비활성이 된다
                failedNos.add(policyNo);
                log.warn("잡알리오 공고 {} 정규화 실패 — 건너뜀: {}", policyNo, e.getMostSpecificCause().getMessage());
                continue;
            }
            policies++;
            selectedNos.add(policyNo);
            sidoLinks += links[0];
            jobLinks += links[1];
            categoryLinks += links[2];
        }

        int maxFailures = Math.max(MIN_FAILURE_LIMIT, rawRows.size() / 100);
        if (failedNos.size() > maxFailures) {
            throw new IllegalStateException("잡알리오 정규화 실패가 " + failedNos.size() + "건으로 허용치(" + maxFailures
                    + "건)를 넘어 전체를 되돌립니다. 처음 실패한 공고: " + failedNos.get(0));
        }
        if (selectedNos.isEmpty()) {
            throw new IllegalStateException("잡알리오 선정 공고가 0건이라 비활성 처리를 하지 않고 중단합니다. "
                    + "성공한 수집(collect_run 의 alio SUCCESS)이 있는지, policy_raw 가 비어 있지 않은지 확인하십시오.");
        }

        // 반영하기 전에 몇 건이 비활성될지 세고, 상한을 넘으면 반영하지 않고 멈춘다(대량 비활성 방지)
        int toDeactivate = store.countToDeactivate(SOURCE, selectedNos);
        if (allowMassDeactivation) {
            if (toDeactivate > MassDeactivationGuard.limitFor(activeBefore)) {
                log.warn("잡알리오 대량 비활성 강제 반영 — 활성 {}건 중 {}건 비활성 (상한 {}건)",
                        activeBefore, toDeactivate, MassDeactivationGuard.limitFor(activeBefore));
            }
        } else {
            MassDeactivationGuard.check(SOURCE, activeBefore, toDeactivate);
        }
        int deactivated = store.deactivateOthers(SOURCE, selectedNos);

        if (!unknownRegions.isEmpty()) {
            log.warn("잡알리오 시도 매핑에 없는 근무지 이름 {}개 (근무지를 하나도 못 찾은 공고 {}건): {}",
                    unknownRegions.size(), noRegion, unknownRegions);
        }
        if (!unknownHireTypes.isEmpty()) {
            log.warn("잡알리오 묶음표에 없는 고용형태 {}개 (칩이 하나도 없는 공고 {}건): {}",
                    unknownHireTypes.size(), uncategorized, unknownHireTypes);
        }
        log.info("잡알리오 정규화 완료 — policy={} sido={} job={} category={} 지역없음={} 분류없음={} skipped={} failed={} "
                        + "deactivated={} ({}ms)",
                policies, sidoLinks, jobLinks, categoryLinks, noRegion, uncategorized, skipped, failedNos.size(),
                deactivated, System.currentTimeMillis() - startedMs);
        return new NormalizeResult(rawRows.size(), policies, sidoLinks, jobLinks, categoryLinks,
                uncategorized, skipped, failedNos.size(), deactivated, 0);
    }

    /** 원본 한 건을 policy 행 값으로 바꾼다. */
    PolicyRow toRow(JsonNode n, String policyNo) {
        String startText = text(n, "pbancBgngYmd");
        String endText = text(n, "pbancEndYmd");
        LocalDate start = date(startText);
        LocalDate end = date(endText);
        boolean openEnded = end == null && parse(endText) != null;
        String period = null;
        if (start != null && openEnded) {
            period = startText + " ~ 상시";
        } else if (start != null && end != null) {
            period = startText + " ~ " + endText;
        } else if (end != null) {
            period = "~ " + endText;
        }

        return new PolicyRow(
                policyNo,
                TextCleaner.clean(text(n, "recrutPbancTtl")),
                RecruitChips.CATEGORY_LARGE,
                spaced(text(n, "hireTypeNmLst")),
                null,
                null,
                "N",
                null, null, null, null,
                null,
                supportContent(n),
                null,
                null,
                TextCleaner.clean(text(n, "aplyQlfcCn")),
                preference(n),
                period,
                start,
                end,
                detailUrl(policyNo),
                orgUrl(text(n, "srcUrl")),
                TextCleaner.clean(text(n, "instNm")),
                null);
    }

    /**
     * 상세 조회(지원 내용 보기)에 보일 글. 테이블 칼럼에 없는 채용 정보를 읽기 좋은 순서로 모은다.
     * 전형 안내(scrnprcdrMthdExpln)는 담당자 연락처가 섞여 있어 넣지 않고, 원문에서 확인하라고 안내한다.
     */
    String supportContent(JsonNode n) {
        StringBuilder out = new StringBuilder();
        line(out, "고용형태", spaced(text(n, "hireTypeNmLst")));
        line(out, "채용 구분", RecruitChips.recruitTypeText(text(n, "recrutSeNm")));
        line(out, "근무지", spaced(text(n, "workRgnNmLst")));
        String people = text(n, "recrutNope");
        line(out, "채용 인원", people == null || !people.strip().matches("[1-9]\\d*") ? null : people.strip() + "명");
        line(out, "학력", spaced(text(n, "acbgCondNmLst")));
        String ncs = spaced(text(n, "ncsCdNmLst"));
        line(out, "직무 분야", ncs == null ? null : ncs.replace('.', '·'));
        if ("Y".equalsIgnoreCase(String.valueOf(text(n, "replmprYn")).strip())) {
            line(out, "대체인력", "예 (휴직 등의 대체 채용)");
        }
        line(out, "기관", text(n, "instNm"));
        line(out, ServiceNotes.ALIO_PROCESS_LABEL, ServiceNotes.ALIO_PROCESS);
        section(out, "지원 자격", text(n, "aplyQlfcCn"));
        section(out, "우대 사항", text(n, "prefCn") != null ? text(n, "prefCn") : text(n, "prefCondCn"));
        section(out, "결격 사유", text(n, "disqlfcRsn"));
        String body = out.toString().strip();
        return body.isEmpty() ? null : body;
    }

    /** 우대 사항. 긴 글(prefCn)이 없으면 요약(prefCondCn)을 쓴다(실측: 둘 다 있으면 내용이 같았다). */
    private String preference(JsonNode n) {
        String pref = TextCleaner.clean(text(n, "prefCn"));
        return pref != null ? pref : TextCleaner.clean(text(n, "prefCondCn"));
    }

    /** 잡알리오 공고 원문 주소. 번호가 숫자일 때만 만든다. */
    static String detailUrl(String policyNo) {
        return policyNo != null && policyNo.strip().matches("\\d+") ? DETAIL_URL + policyNo.strip() : null;
    }

    /**
     * 기관 채용 페이지(srcUrl)를 링크로 쓸 수 있게 다듬는다. 실측 547건 중 28건이 http 로 시작하지 않았다.
     *  - 앞에 공백 · 탭이 붙은 주소(5건): 공백을 지워 쓴다.
     *  - 'www.' 로 시작하는 주소(9건): https:// 를 붙인다.
     *  - '.' · '없음' · '해당없음' · '/' 같은 값(14건): 링크로 만들지 않는다.
     */
    static String orgUrl(String url) {
        String u = url == null ? null : url.strip();
        if (u == null || u.isEmpty()) {
            return null;
        }
        if (u.matches("(?i)^https?://\\S+")) {
            return u;
        }
        if (u.matches("(?i)^www\\.[\\w.-]+\\.[a-z]{2,}(/\\S*)?$")) {
            return "https://" + u;
        }
        return null;
    }

    private static List<String> split(String csv) {
        List<String> out = new ArrayList<>();
        if (csv == null) {
            return out;
        }
        for (String token : csv.split(",")) {
            String t = token.strip();
            if (!t.isEmpty()) {
                out.add(t);
            }
        }
        return out;
    }

    /** "경남,경기" → "경남, 경기" */
    private static String spaced(String csv) {
        List<String> parts = split(TextCleaner.clean(csv));
        return parts.isEmpty() ? null : String.join(", ", parts);
    }

    private static void line(StringBuilder out, String label, String value) {
        String v = TextCleaner.clean(value);
        if (v != null) {
            out.append(label).append(": ").append(v).append('\n');
        }
    }

    private static void section(StringBuilder out, String label, String value) {
        String v = TextCleaner.clean(value);
        if (v != null) {
            out.append('\n').append('[').append(label).append("]\n").append(v).append('\n');
        }
    }

    /** YYYYMMDD → 날짜. 2050년 이후(상시)나 읽을 수 없는 값은 null. */
    static LocalDate date(String yyyymmdd) {
        LocalDate d = parse(yyyymmdd);
        return d == null || !d.isBefore(OPEN_ENDED_FROM) ? null : d;
    }

    private static LocalDate parse(String yyyymmdd) {
        if (yyyymmdd == null || !yyyymmdd.strip().matches("\\d{8}")) {
            return null;
        }
        try {
            return LocalDate.parse(yyyymmdd.strip(), YYYYMMDD);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /**
     * 필드 값을 JSON 이스케이프를 푼 문자열로 꺼낸다(\r\n → 줄바꿈). 숫자 필드(recrutPblntSn · recrutNope)는 숫자를 문자열로 돌려준다.
     * Jackson 2 → 3 에서 값 추출 메서드 이름이 바뀌었으므로, 버전과 관계없는 toString() + readValue 로 꺼낸다.
     */
    private String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        if (v.isMissingNode() || v.isNull()) {
            return null;
        }
        String raw = v.toString();
        String value = raw.startsWith("\"") ? objectMapper.readValue(raw, String.class) : raw;
        return value.isBlank() ? null : value;
    }
}
