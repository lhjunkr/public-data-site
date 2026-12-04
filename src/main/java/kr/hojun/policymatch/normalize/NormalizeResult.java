package kr.hojun.policymatch.normalize;

/**
 * 정규화 적재 결과.
 *
 * @param candidates    선정 규칙에 맞은 원본 건수
 * @param policies      policy 테이블에 적재된 건수(모두 active = TRUE)
 * @param regionLinks   policy_region 에 연결된 행 수
 * @param jobLinks      policy_job 에 연결된 행 수
 * @param categoryLinks policy_category 에 연결된 행 수
 * @param uncategorized 묶음표에 맞는 칩이 하나도 없는 정책 수. 이 정책들은 매칭 결과에 나오지 않는다
 * @param skipped       정책 번호가 없거나 싣지 않기로 한 행이라 건너뛴 건수(예: 지방공공기관 비상임 임원 공모)
 * @param failed        DB 에 넣다가 실패해 건너뛴 정책 수(예: 값이 칼럼 길이보다 김). 원인은 서버 로그에 있다
 * @param deactivated   이번 실행에서 선정 규칙에서 빠져 비활성(active = FALSE)으로 바뀐 건수
 * @param duplicates    다른 출처에 같은 공고(같은 식별자)가 있어 싣지 않은 건수. 온통청년은 항상 0
 */
public record NormalizeResult(int candidates, int policies, int regionLinks, int jobLinks, int categoryLinks,
                              int uncategorized, int skipped, int failed, int deactivated, int duplicates) {}
