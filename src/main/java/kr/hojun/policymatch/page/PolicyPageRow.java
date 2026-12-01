package kr.hojun.policymatch.page;

import java.time.LocalDate;
import java.util.List;

/**
 * 상세 페이지 한 장에 필요한 DB 값 그대로 (12/22). 화면에 보일 글로 바꾸는 일은 PolicyPageView 가 한다.
 *
 * @param chips 이 정책의 열린 칩 코드 ("탭.칩", 예: housing.rent). 분류 이름을 만들 때 쓴다
 */
public record PolicyPageRow(
        long id,
        String source,
        String title,
        String categoryLarge,
        String categoryMedium,
        String supervisingOrg,
        String description,
        String supportContent,
        String applyMethod,
        String extraQualification,
        Integer minAge,
        Integer maxAge,
        String earnCndSeCd,
        Long earnMinAmt,
        Long earnMaxAmt,
        String earnEtcCn,
        String applyPeriodText,
        String applyPeriodCd,
        LocalDate applyStartDate,
        LocalDate applyEndDate,
        String applyUrl,
        String refUrl,
        List<String> chips) {

    public PolicyPageRow withChips(List<String> codes) {
        return new PolicyPageRow(id, source, title, categoryLarge, categoryMedium, supervisingOrg,
                description, supportContent, applyMethod, extraQualification,
                minAge, maxAge, earnCndSeCd, earnMinAmt, earnMaxAmt, earnEtcCn,
                applyPeriodText, applyPeriodCd, applyStartDate, applyEndDate, applyUrl, refUrl,
                List.copyOf(codes));
    }
}
