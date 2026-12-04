package kr.hojun.policymatch.match;

import java.time.LocalDate;
import java.util.List;

/**
 * 매칭 결과 한 건. 지원 내용 같은 긴 글은 담지 않는다(정책별 상세 조회 {@link PolicyDetail} 로 따로 받는다).
 *
 * 배경: docs/decisions.md D-003 · D-018 · D-027 · D-029 · D-033
 *
 * @param incomeNote       소득 조건이 문장으로만 있을 때(0043003) 그 원문. 화면에 그대로 보여 준다
 * @param needsCheck       추가 자격 조건 원문이 있으면 true → 화면에 "확인 필요" 뱃지
 * @param categories       이 정책이 속한 열린 칩 코드("탭.칩", 예: housing.rent). 이름은 GET /api/v1/categories 로 얻는다
 * @param source           출처 코드(youth · kstartup · myhome · alio · cleaneye). 화면은 출처를 표시하고,
 *                         소득 칸이 없는 출처는 소득 표시를 숨긴다
 * @param applyStartDate   접수 시작일(없으면 null). 오늘(한국 날짜)보다 뒤면 화면이 "접수 예정" 배지를 단다
 * @param applyEndDate     마감일. null 이면 상시 모집이다(공고형은 2050년 이후 마감을 상시로 저장).
 *                         화면의 D-n · 오늘 마감 · 상시 배지와 마감 임박 정렬에 쓴다. JSON 에는 "2026-12-20" 형식으로 나간다
 * @param ageFree          "나이 무관" 배지. 매칭과 같은 규칙(최소 · 최대 나이가 모두 0 또는 없음)으로 정한다.
 *                         원본에 나이 칸이 있는 출처(온통청년 · K-Startup)만 true 가 될 수 있다.
 *                         나이 칸이 없는 출처의 빈 값은 "제한 없음"이 아니라 "모름"이기 때문이다
 * @param periodNeedsCheck 마감일이 없는데 원본(온통청년)의 신청기간 구분이 '마감'(0057003)이면 true.
 *                         화면은 '상시' 대신 '신청기간 확인'을 보여 준다. 결과에서 빼지 않는 이유는
 *                         이 구분에 지금도 운영 중인 정책이 섞여 있기 때문이다(실측)
 */
public record MatchedPolicy(
        long id,
        String title,
        String categoryLarge,
        String categoryMedium,
        String applyPeriodText,
        String applyUrl,
        String refUrl,
        IncomeStatus incomeStatus,
        String incomeNote,
        boolean needsCheck,
        List<String> categories,
        String source,
        LocalDate applyStartDate,
        LocalDate applyEndDate,
        boolean ageFree,
        boolean periodNeedsCheck) {

    public MatchedPolicy withCategories(List<String> chips) {
        return new MatchedPolicy(id, title, categoryLarge, categoryMedium, applyPeriodText,
                applyUrl, refUrl, incomeStatus, incomeNote, needsCheck, List.copyOf(chips), source,
                applyStartDate, applyEndDate, ageFree, periodNeedsCheck);
    }
}
