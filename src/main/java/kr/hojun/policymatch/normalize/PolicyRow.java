package kr.hojun.policymatch.normalize;

import java.time.LocalDate;

/**
 * policy 테이블 한 행에 넣을 값. 출처별 정규화기가 원본을 이 형태로 바꾸고, PolicyStore 가 그대로 저장한다.
 * 필드 이름은 policy 테이블 칼럼과 같다. 출처에 없는 값은 null 로 둔다(예: 나이 · 소득 칸이 없는 출처).
 */
public record PolicyRow(
        String policyNo,
        String title,
        String categoryLarge,
        String categoryMedium,
        Integer minAge,
        Integer maxAge,
        String ageLimitYn,
        String earnCndSeCd,
        Long earnMinAmt,
        Long earnMaxAmt,
        String earnEtcCn,
        String description,
        String supportContent,
        String applyMethod,
        String requiredDocuments,
        String extraQualification,
        String etcMatters,
        String applyPeriodText,
        LocalDate applyStartDate,
        LocalDate applyEndDate,
        String applyUrl,
        String refUrl,
        String supervisingOrg,
        Integer viewCount) {}
