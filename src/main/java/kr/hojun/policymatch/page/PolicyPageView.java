package kr.hojun.policymatch.page;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import kr.hojun.policymatch.category.CategoryCatalog;
import kr.hojun.policymatch.category.CategoryProperties;
import kr.hojun.policymatch.collect.Source;
import kr.hojun.policymatch.usage.RedirectTarget;
import org.springframework.web.util.HtmlUtils;

/**
 * 상세 페이지(/p/{id}) 템플릿(templates/policy.html)에 넘기는 값.
 * DB 값(PolicyPageRow)을 화면에 보일 글로 미리 바꿔 두어 템플릿에는 조건 · 계산이 거의 없다(테스트하기 쉬운 곳에 로직을 둔다).
 *
 * [미리보기 문구 규칙] summary = og:description · meta description
 *  - 분류 · 마감 · 출처만 쓴다. 지원 내용 같은 원문은 넣지 않는다. 카카오 · 검색엔진의 미리보기 저장소에 원문이 복사되지 않게 하기 위해서다.
 *  - 마감은 "D-5" 가 아니라 "2026년 12월 31일 마감"처럼 날짜로 쓴다. 카카오는 미리보기를 캐시해 두고 다시 쓰므로
 *    D-n 은 다음 날부터 틀린 값이 된다. 날짜는 언제 봐도 맞다.
 *
 * 배경: docs/decisions.md D-023 · D-030 · D-033 · D-035
 *
 * @param url               이 페이지의 대표 주소(canonical · og:url). 운영 도메인 기준
 * @param summary           미리보기 문구(og:description · meta description)
 * @param indexable         검색엔진 색인 허용 여부(SearchIndexRule). false 면 noindex
 * @param deadlineTitle     배지에 마우스를 올리면 보이는 설명. 없으면 null
 * @param closed            마감이 지났는지. true 면 상단에 "신청이 마감된 공고입니다" 안내
 * @param hasApplyLink      "신청하기"(/go/{id})를 보일지. 저장된 주소가 http(s) 일 때만 true
 * @param hasRefLink        "참고 링크"(/go/{id}?to=ref)를 보일지
 * @param ageText           나이 조건. 원본에 나이 칸이 없는 출처는 null(모름 → 표시 안 함)
 * @param incomeText        소득 조건. 소득 구분 코드가 없는 정책(공고형 출처 등)은 null
 * @param sourceCode        출처 코드(youth 등). 즐겨찾기에 저장할 때 쓴다
 * @param applyStartDate    접수 시작일. 즐겨찾기에 저장해 두면 즐겨찾기 창이 배지를 다시 계산한다
 * @param applyEndDate      마감일. 용도는 위와 같다
 * @param calendarAvailable 캘린더 추가 버튼을 보일지: 마감일이 있고 아직 지나지 않았을 때만 true
 * @param googleCalendarUrl 구글 캘린더 "일정 만들기" 주소. 캘린더 추가가 불가능하면 null
 */
public record PolicyPageView(
        long id,
        String title,
        String url,
        String summary,
        boolean indexable,
        String categoryText,
        String sourceLabel,
        String sourceCredit,
        String sourceUrl,
        String supervisingOrg,
        String deadlineText,
        String deadlineCss,
        String deadlineTitle,
        boolean closed,
        boolean ageFree,
        boolean needsCheck,
        String applyPeriodText,
        boolean hasApplyLink,
        boolean hasRefLink,
        String description,
        String supportContent,
        String ageText,
        String incomeText,
        String extraQualification,
        String applyMethod,
        String sourceCode,
        LocalDate applyStartDate,
        LocalDate applyEndDate,
        boolean periodNeedsCheck,
        boolean calendarAvailable,
        String googleCalendarUrl) {

    /** 원본에 나이 칸이 있는 출처. 이 출처들만 나이 조건 · "나이 무관"을 말할 수 있다(매칭 SQL 과 같은 기준). */
    static final Set<String> AGE_SOURCES = Set.of(Source.YOUTH.code(), Source.KSTARTUP.code());

    /** 온통청년 신청기간 구분 '마감'. 마감일이 없는데 이 값이면 '상시' 대신 '신청기간 확인'을 보여 준다. */
    static final String PERIOD_CLOSED_CODE = "0057003";

    /** 미리보기 문구 안 분류 이름의 글자 수 상한. 카카오 미리보기는 두 줄 정도만 보인다. */
    static final int CATEGORY_MAX = 40;

    /** 출처 표시(화면 하단 footer 와 같은 문구 · 주소). */
    record SourceInfo(String label, String credit, String siteUrl) {}

    static final Map<String, SourceInfo> SOURCES = Map.of(
            Source.YOUTH.code(), new SourceInfo("온통청년",
                    "온통청년 청년정책 Open API (국무조정실 · 한국고용정보원)", "https://www.youthcenter.go.kr"),
            Source.KSTARTUP.code(), new SourceInfo("K-Startup",
                    "K-Startup 사업공고 조회서비스 (창업진흥원 · 공공데이터포털)", "https://www.k-startup.go.kr"),
            Source.MYHOME.code(), new SourceInfo("마이홈",
                    "마이홈 공공주택 모집공고 조회 서비스 (국토교통부 · 공공데이터포털)", "https://www.myhome.go.kr"),
            Source.ALIO.code(), new SourceInfo("잡알리오",
                    "잡알리오 공공기관 채용정보 조회서비스 (재정경제부 · 공공데이터포털)", "https://job.alio.go.kr"),
            Source.CLEANEYE.code(), new SourceInfo("클린아이 잡플러스",
                    "클린아이 잡플러스 지방공공기관 채용정보 조회서비스 (행정안전부 · 공공데이터포털)", "https://job.cleaneye.go.kr"));

    /** 마감 배지(화면 index.html 의 deadlineBadge 와 같은 규칙). */
    record Deadline(String text, String css, String title, boolean closed, String summary) {}

    /**
     * DB 값으로 화면에 넘길 값을 만든다.
     *
     * @param row     DB 값
     * @param catalog 칩 코드 → 탭 · 칩 이름 변환에 쓴다
     * @param today   오늘(한국 날짜)
     * @param baseUrl 운영 주소(예: https://chajaga.com). 끝에 / 없이
     */
    public static PolicyPageView of(PolicyPageRow row, CategoryCatalog catalog, LocalDate today, String baseUrl) {
        boolean periodNeedsCheck = row.applyEndDate() == null && PERIOD_CLOSED_CODE.equals(row.applyPeriodCd());
        Deadline deadline = deadline(row.applyStartDate(), row.applyEndDate(), periodNeedsCheck, today);
        SourceInfo source = SOURCES.getOrDefault(row.source(), new SourceInfo(row.source(), row.source(), null));
        String category = categoryText(row, catalog);
        String supportContent = display(row.supportContent());
        String description = display(row.description());
        if (description != null && description.equals(supportContent)) {
            description = null;   // 같은 글을 두 번 보여 주지 않는다
        }
        String title = display(row.title());
        String url = baseUrl + "/p/" + row.id();
        boolean calendar = row.applyEndDate() != null && !row.applyEndDate().isBefore(today);

        return new PolicyPageView(
                row.id(),
                title != null ? title : "정책",
                url,
                summary(category, deadline, source),
                SearchIndexRule.indexable(row.source(), row.applyEndDate(), today),
                category,
                source.label(),
                source.credit(),
                source.siteUrl(),
                display(row.supervisingOrg()),
                deadline.text(),
                deadline.css(),
                deadline.title(),
                deadline.closed(),
                ageFree(row),
                display(row.extraQualification()) != null,
                display(row.applyPeriodText()),
                RedirectTarget.of(row.applyUrl()).isPresent(),
                RedirectTarget.of(row.refUrl()).isPresent(),
                description,
                supportContent,
                ageText(row),
                incomeText(row),
                display(row.extraQualification()),
                display(row.applyMethod()),
                row.source(),
                row.applyStartDate(),
                row.applyEndDate(),
                periodNeedsCheck,
                calendar,
                calendar ? googleCalendarUrl(title != null ? title : "정책", row.applyEndDate(), url) : null);
    }

    /**
     * 구글 캘린더 "일정 만들기" 주소. 안드로이드의 구글 캘린더 앱은 .ics 파일을 바로 열지 못하는 경우가 많아 함께 제공한다.
     * 하루 종일 일정은 dates=시작일/다음 날(끝 날짜는 포함하지 않음). 누르면 사용자가 구글 계정 화면에서 저장 여부를 직접 고른다.
     */
    static String googleCalendarUrl(String title, LocalDate deadline, String pageUrl) {
        String dates = deadline.format(DateTimeFormatter.BASIC_ISO_DATE) + "/"
                + deadline.plusDays(1).format(DateTimeFormatter.BASIC_ISO_DATE);
        return "https://calendar.google.com/calendar/render?action=TEMPLATE"
                + "&text=" + encode("[마감] " + title)
                + "&dates=" + dates
                + "&details=" + encode("찾아가에서 추가한 신청 마감일입니다. 마감 시각과 최종 자격은 신청처에서 확인하세요.\n" + pageUrl);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    // ---- 마감 ----------------------------------------------------------------

    static Deadline deadline(LocalDate start, LocalDate end, boolean periodNeedsCheck, LocalDate today) {
        if (start != null && start.isAfter(today)) {
            return new Deadline("접수 예정 · " + start.getMonthValue() + "/" + start.getDayOfMonth() + "부터",
                    "badge-upcoming", null, false, longDate(start) + " 접수 시작");
        }
        if (end == null) {
            if (periodNeedsCheck) {
                return new Deadline("신청기간 확인", "badge-check",
                        "원본(온통청년)에는 신청이 '마감'으로 되어 있지만 마감일이 없고, 지금도 운영 중인 정책이 섞여 있어 그대로 보여 드립니다. 신청처에서 확인하세요.",
                        false, "신청기간은 신청처에서 확인");
            }
            return new Deadline("상시", "badge-always", null, false, "상시 신청");
        }
        long days = ChronoUnit.DAYS.between(today, end);
        if (days < 0) {
            return new Deadline("마감", "badge-closed", null, true, longDate(end) + " 신청 마감됨");
        }
        if (days == 0) {
            return new Deadline("오늘 마감", "badge-today", null, false, longDate(end) + " 마감");
        }
        return new Deadline("D-" + days, days <= 7 ? "badge-soon" : "badge-dday", null, false, longDate(end) + " 마감");
    }

    static String longDate(LocalDate date) {
        return date.getYear() + "년 " + date.getMonthValue() + "월 " + date.getDayOfMonth() + "일";
    }

    // ---- 분류 ----------------------------------------------------------------

    /**
     * 분류 이름. "주거 · 전월세 · 주택, 금융·복지 · 건강" 형식이다(화면 index.html 의 categoryLabel 과 같은 형식).
     * 칩은 묶음표(application.yml) 순서로 적는다. 열린 칩이 없으면 원본의 "대분류 > 중분류"를 쓴다.
     * 서버 즐겨찾기 목록(member.FavoriteStore)도 같은 이름을 쓰도록 public 으로 둔다.
     */
    public static String categoryText(PolicyPageRow row, CategoryCatalog catalog) {
        Map<String, List<String>> byTab = new LinkedHashMap<>();
        for (CategoryProperties.Tab tab : catalog.openTabs()) {
            for (CategoryProperties.Chip chip : tab.chips()) {
                if (row.chips().contains(tab.code() + "." + chip.code())) {
                    byTab.computeIfAbsent(tab.name(), name -> new ArrayList<>()).add(chip.name());
                }
            }
        }
        if (!byTab.isEmpty()) {
            List<String> groups = new ArrayList<>();
            byTab.forEach((tab, chips) -> groups.add(tab + " · " + String.join(" · ", chips)));
            return String.join(", ", groups);
        }
        String large = display(row.categoryLarge());
        String medium = display(row.categoryMedium());
        if (large == null) {
            return medium;
        }
        return medium == null ? large : large + " > " + medium;
    }

    // ---- 조건 ----------------------------------------------------------------

    static boolean ageFree(PolicyPageRow row) {
        return AGE_SOURCES.contains(row.source()) && zero(row.minAge()) && zero(row.maxAge());
    }

    /** 나이 조건 문구. 매칭과 같은 규칙(0 또는 빈 값이면 그쪽 경계가 없음)을 쓴다. 나이 칸이 없는 출처는 null. */
    static String ageText(PolicyPageRow row) {
        if (!AGE_SOURCES.contains(row.source())) {
            return null;
        }
        boolean noMin = zero(row.minAge());
        boolean noMax = zero(row.maxAge());
        if (noMin && noMax) {
            return "나이 제한 없음";
        }
        if (noMin) {
            return "만 " + row.maxAge() + "세 이하";
        }
        if (noMax) {
            return "만 " + row.minAge() + "세 이상";
        }
        if (row.minAge() > row.maxAge()) {
            return "원본의 나이 값이 뒤바뀌어 있어 판단할 수 없습니다. 신청처에서 확인하세요.";
        }
        return "만 " + row.minAge() + " ~ " + row.maxAge() + "세";
    }

    /** 소득 조건 문구(금액은 만원 단위). 소득 구분 코드가 없으면 null. */
    static String incomeText(PolicyPageRow row) {
        String code = row.earnCndSeCd();
        if (code == null) {
            return null;
        }
        return switch (code) {
            case "0043001" -> "소득 조건 없음";
            case "0043002" -> {
                boolean hasMax = row.earnMaxAmt() != null && row.earnMaxAmt() > 0;
                boolean hasMin = row.earnMinAmt() != null && row.earnMinAmt() > 0;
                if (hasMax && hasMin) {
                    // 하한 칸에 다른 대상의 기준이 들어간 사례가 있어 "하한 ~ 상한" 범위로 단정하지 않는다
                    yield "연소득 기준 " + won(row.earnMinAmt()) + " · " + won(row.earnMaxAmt())
                            + " (대상별로 기준이 다를 수 있습니다. 원문을 확인하세요)";
                }
                if (hasMax) {
                    yield "연소득 " + won(row.earnMaxAmt()) + " 이하";
                }
                yield "연소득 기준이 있습니다. 원문을 확인하세요.";
            }
            default -> {
                String etc = display(row.earnEtcCn());
                yield etc != null ? etc : "소득 기준이 글로만 적혀 있습니다. 원문을 확인하세요.";
            }
        };
    }

    private static String won(long manwon) {
        return String.format(Locale.ROOT, "%,d만원", manwon);
    }

    private static boolean zero(Integer value) {
        return value == null || value == 0;
    }

    // ---- 미리보기 문구 · 글 다듬기 ----------------------------------------------------

    static String summary(String category, Deadline deadline, SourceInfo source) {
        List<String> parts = new ArrayList<>();
        if (category != null && !category.isBlank()) {
            parts.add(category.length() > CATEGORY_MAX ? category.substring(0, CATEGORY_MAX) + "…" : category);
        }
        parts.add(deadline.summary());
        parts.add("출처: " + source.label());
        return String.join(" | ", parts);
    }

    /**
     * 원본 글을 화면에 보일 글로 다듬는다. 비었으면 null.
     * 온통청년 글에는 줄바꿈이 문자 그대로의 "\n"(역슬래시 + n)으로 들어 있고 &middot; 같은 HTML 엔티티가 남아 있다
     * (화면 index.html 의 cleanSupportContent 와 같은 처리).
     *  - 엔티티는 HtmlUtils 로 한 번만 푼다. 정규화의 TextCleaner 는 일부 이름(&amp; 등)만 풀어서 &middot; 가 남는다.
     *  - 이스케이프(< → &lt;)는 여기서 하지 않는다. 템플릿(th:text)이 하므로, 여기서도 하면 화면에 &amp;lt; 가 보인다.
     */
    static String display(String raw) {
        if (raw == null) {
            return null;
        }
        String text = HtmlUtils.htmlUnescape(raw.replace("\\n", "\n"))
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .strip();
        return text.isEmpty() ? null : text;
    }
}
