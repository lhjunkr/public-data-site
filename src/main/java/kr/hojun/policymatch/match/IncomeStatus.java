package kr.hojun.policymatch.match;

/**
 * 소득 조건 판정 결과 (충족 / 미충족 / 판단불가).
 * 이 서비스는 자격을 확정하는 곳이 아니라 후보를 좁혀 주는 곳이므로 '판단불가'도 결과에 남긴다.
 *
 * 배경: docs/decisions.md D-002
 */
public enum IncomeStatus {
    MET,      // 충족
    NOT_MET,  // 미충족
    UNKNOWN   // 판단불가
}
