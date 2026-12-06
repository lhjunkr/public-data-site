package kr.hojun.policymatch.admin;

/**
 * 관리자 화면의 정책 한 줄(검색 결과 · 숨긴 목록).
 *
 * @param id           우리 DB 의 정책 번호. 상세 페이지 /p/{id}
 * @param source       출처 코드(youth · kstartup …)
 * @param sourceLabel  출처 이름(온통청년 · K-Startup …)
 * @param policyNo     원본의 식별자
 * @param title        제목
 * @param active       원본에 있어 서비스 대상인지(정규화가 정함, D-014)
 * @param hidden       관리자가 숨겼는지(D-036)
 * @param hiddenReason 숨긴 사유. 숨기지 않았으면 null
 * @param hiddenAt     숨긴 시각 "yyyy-MM-dd HH:mm". 숨기지 않았으면 null
 */
public record AdminPolicyItem(long id, String source, String sourceLabel, String policyNo, String title,
                              boolean active, boolean hidden, String hiddenReason, String hiddenAt) {}
