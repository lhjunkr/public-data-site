package kr.hojun.policymatch.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import kr.hojun.policymatch.category.CategoryCatalog;
import kr.hojun.policymatch.category.CategoryProperties;
import kr.hojun.policymatch.category.CategoryProperties.Chip;
import kr.hojun.policymatch.category.CategoryProperties.Tab;
import org.junit.jupiter.api.Test;

/**
 * 상세 페이지에 보일 값: 마감 배지 · 미리보기 문구 · 나이 · 소득 · 분류 · 글 다듬기.
 *
 * 배경: docs/decisions.md D-033
 */
class PolicyPageViewTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 22);
    static final String BASE = "https://chajaga.com";

    final CategoryCatalog catalog = new CategoryCatalog(new CategoryProperties(List.of(
            new Tab("housing", "주거", true, List.of(
                    new Chip("rent", "전월세", List.of("전월세 및 주거급여 지원")),
                    new Chip("house", "주택", List.of("주택 및 거주지")))),
            new Tab("welfare", "금융·복지", true, List.of(
                    new Chip("health", "건강", List.of("건강")))))));

    @Test
    void 미리보기_문구는_분류_날짜로_쓴_마감_출처만_담고_원문은_담지_않는다() {
        PolicyPageView view = PolicyPageView.of(
                row("youth", "청년 월세 지원", TODAY.plusDays(9), "월세 최대 20만원\\n12개월", List.of("housing.rent")),
                catalog, TODAY, BASE);

        assertEquals("주거 · 전월세 | 2026년 12월 31일 마감 | 출처: 온통청년", view.summary());
        assertFalse(view.summary().contains("20만원"));
        assertEquals("https://chajaga.com/p/7", view.url());
        assertEquals("D-9", view.deadlineText());
        assertEquals("badge-dday", view.deadlineCss());
        assertFalse(view.indexable());
    }

    @Test
    void 원문의_글자_그대로_역슬래시_n은_줄바꿈으로_엔티티는_글자로_바꾼다() {
        PolicyPageView view = PolicyPageView.of(
                row("youth", "t", null, "월세 지원&middot;X\\n기술개발(R&amp;D)", List.of()), catalog, TODAY, BASE);

        // &middot; 처럼 TextCleaner 가 모르는 이름도 푼다(화면 index.html 은 브라우저가 푼다). 이스케이프는 템플릿이 한다
        assertEquals("월세 지원·X\n기술개발(R&D)", view.supportContent());
    }

    @Test
    void 마감_배지는_화면과_같은_규칙이다() {
        assertEquals("접수 예정 · 12/25부터",
                PolicyPageView.deadline(TODAY.plusDays(3), TODAY.plusDays(10), false, TODAY).text());
        assertEquals("상시", PolicyPageView.deadline(null, null, false, TODAY).text());
        assertEquals("신청기간 확인", PolicyPageView.deadline(null, null, true, TODAY).text());
        assertEquals("오늘 마감", PolicyPageView.deadline(null, TODAY, false, TODAY).text());
        assertEquals("badge-soon", PolicyPageView.deadline(null, TODAY.plusDays(7), false, TODAY).css());
        assertEquals("badge-dday", PolicyPageView.deadline(null, TODAY.plusDays(8), false, TODAY).css());

        PolicyPageView.Deadline closed = PolicyPageView.deadline(null, TODAY.minusDays(1), false, TODAY);
        assertEquals("마감", closed.text());
        assertTrue(closed.closed());
        assertEquals("2026년 12월 21일 신청 마감됨", closed.summary());
    }

    @Test
    void 신청기간_확인은_마감일이_없고_원본_구분이_마감일_때만() {
        PolicyPageRow periodClosed = withPeriod(row("youth", "t", null, null, List.of()), "0057003");
        assertEquals("신청기간 확인", PolicyPageView.of(periodClosed, catalog, TODAY, BASE).deadlineText());

        PolicyPageRow hasEnd = withPeriod(row("youth", "t", TODAY.plusDays(3), null, List.of()), "0057003");
        assertEquals("D-3", PolicyPageView.of(hasEnd, catalog, TODAY, BASE).deadlineText());
    }

    @Test
    void 나이는_나이_칸이_있는_출처만_적는다() {
        assertEquals("만 19 ~ 39세", PolicyPageView.ageText(withAge(row("youth", "t", null, null, List.of()), 19, 39)));
        assertEquals("만 18세 이상", PolicyPageView.ageText(withAge(row("youth", "t", null, null, List.of()), 18, 0)));
        assertEquals("만 39세 이하", PolicyPageView.ageText(withAge(row("kstartup", "t", null, null, List.of()), null, 39)));
        assertEquals("나이 제한 없음", PolicyPageView.ageText(withAge(row("youth", "t", null, null, List.of()), 0, 0)));
        assertTrue(PolicyPageView.ageText(withAge(row("youth", "t", null, null, List.of()), 40, 19)).contains("판단할 수 없습니다"));
        // 마이홈 · 잡알리오 · 지방공공기관은 나이 필드가 없다 → "제한 없음"이 아니라 "모름"이므로 표시하지 않는다
        assertNull(PolicyPageView.ageText(withAge(row("alio", "t", null, null, List.of()), null, null)));
        assertFalse(PolicyPageView.ageFree(withAge(row("alio", "t", null, null, List.of()), null, null)));
        assertTrue(PolicyPageView.ageFree(withAge(row("youth", "t", null, null, List.of()), 0, 0)));
    }

    @Test
    void 소득은_구분_코드대로_적는다() {
        assertEquals("소득 조건 없음", PolicyPageView.incomeText(withIncome("0043001", null, null, null)));
        assertEquals("연소득 5,000만원 이하", PolicyPageView.incomeText(withIncome("0043002", null, 5000L, null)));
        assertTrue(PolicyPageView.incomeText(withIncome("0043002", 4000L, 6000L, null)).startsWith("연소득 기준 4,000만원 · 6,000만원"));
        assertEquals("중위소득 150% 이하", PolicyPageView.incomeText(withIncome("0043003", null, null, "중위소득 150% 이하")));
        assertNull(PolicyPageView.incomeText(withIncome(null, null, null, null)));
    }

    @Test
    void 분류는_묶음표_순서로_탭과_칩을_적고_칩이_없으면_원본_분류() {
        PolicyPageRow twoTabs = row("youth", "t", null, null, List.of("welfare.health", "housing.house", "housing.rent"));
        assertEquals("주거 · 전월세 · 주택, 금융·복지 · 건강", PolicyPageView.categoryText(twoTabs, catalog));

        PolicyPageRow noChip = row("alio", "t", null, null, List.of());
        assertEquals("채용 > 정규직", PolicyPageView.categoryText(noChip, catalog));
    }

    @Test
    void 신청_링크는_http_주소일_때만_보인다() {
        PolicyPageView view = PolicyPageView.of(row("alio", "t", null, null, List.of()), catalog, TODAY, BASE);
        assertTrue(view.hasApplyLink());
        assertFalse(view.hasRefLink());   // javascript: 주소
    }

    @Test
    void 캘린더는_마감일이_있고_지나지_않았을_때만_마감일_당일은_된다() {
        PolicyPageView future = PolicyPageView.of(row("alio", "채용, 공고", TODAY.plusDays(9), null, List.of()), catalog, TODAY, BASE);
        assertTrue(future.calendarAvailable());
        assertEquals(TODAY.plusDays(9), future.applyEndDate());
        assertEquals("alio", future.sourceCode());
        assertTrue(future.googleCalendarUrl().startsWith("https://calendar.google.com/calendar/render?action=TEMPLATE&text="));
        assertTrue(future.googleCalendarUrl().contains("&dates=20261231/20270101&"));
        // 쉼표 · 공백 · 한글은 주소에 맞게 인코딩된다
        assertTrue(future.googleCalendarUrl().contains("%EC%B1%84%EC%9A%A9%2C+"));

        assertTrue(PolicyPageView.of(row("alio", "t", TODAY, null, List.of()), catalog, TODAY, BASE).calendarAvailable());

        PolicyPageView always = PolicyPageView.of(row("alio", "t", null, null, List.of()), catalog, TODAY, BASE);
        assertFalse(always.calendarAvailable());
        assertNull(always.googleCalendarUrl());

        PolicyPageView past = PolicyPageView.of(row("alio", "t", TODAY.minusDays(1), null, List.of()), catalog, TODAY, BASE);
        assertFalse(past.calendarAvailable());
        assertNull(past.googleCalendarUrl());
    }

    @Test
    void 제목의_앞뒤_공백과_탭은_지운다() {
        assertEquals("청년카페", PolicyPageView.of(row("youth", "청년카페\t ", null, null, List.of()),
                catalog, TODAY, BASE).title());
    }

    // ---- 시험용 행 ----

    static PolicyPageRow row(String source, String title, LocalDate end, String support, List<String> chips) {
        return new PolicyPageRow(7L, source, title, "채용", "정규직", null,
                null, support, null, null,
                null, null, null, null, null, null,
                null, null, null, end,
                "https://apply.example.go.kr", "javascript:alert(1)", chips);
    }

    static PolicyPageRow withAge(PolicyPageRow r, Integer min, Integer max) {
        return new PolicyPageRow(r.id(), r.source(), r.title(), r.categoryLarge(), r.categoryMedium(), r.supervisingOrg(),
                r.description(), r.supportContent(), r.applyMethod(), r.extraQualification(),
                min, max, r.earnCndSeCd(), r.earnMinAmt(), r.earnMaxAmt(), r.earnEtcCn(),
                r.applyPeriodText(), r.applyPeriodCd(), r.applyStartDate(), r.applyEndDate(), r.applyUrl(), r.refUrl(), r.chips());
    }

    static PolicyPageRow withPeriod(PolicyPageRow r, String periodCd) {
        return new PolicyPageRow(r.id(), r.source(), r.title(), r.categoryLarge(), r.categoryMedium(), r.supervisingOrg(),
                r.description(), r.supportContent(), r.applyMethod(), r.extraQualification(),
                r.minAge(), r.maxAge(), r.earnCndSeCd(), r.earnMinAmt(), r.earnMaxAmt(), r.earnEtcCn(),
                r.applyPeriodText(), periodCd, r.applyStartDate(), r.applyEndDate(), r.applyUrl(), r.refUrl(), r.chips());
    }

    static PolicyPageRow withIncome(String code, Long min, Long max, String etc) {
        PolicyPageRow r = row("youth", "t", null, null, List.of());
        return new PolicyPageRow(r.id(), r.source(), r.title(), r.categoryLarge(), r.categoryMedium(), r.supervisingOrg(),
                r.description(), r.supportContent(), r.applyMethod(), r.extraQualification(),
                r.minAge(), r.maxAge(), code, min, max, etc,
                r.applyPeriodText(), r.applyPeriodCd(), r.applyStartDate(), r.applyEndDate(), r.applyUrl(), r.refUrl(), r.chips());
    }
}
