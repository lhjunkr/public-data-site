package kr.hojun.policymatch.guide;

import kr.hojun.policymatch.collect.Source;

/**
 * 출처별 추출 프롬프트 종류 (D-039). 원문 모양이 다르면 같은 칸이라도 찾을 곳 · 기준이 다르다.
 *
 *  - POLICY  정책형(온통청년): 칸이 나뉘어 있음(신청 방법 · 제출 서류 · 추가 자격 …). '신청 주소'는 ONLINE 근거
 *  - HOUSING 주거 공고(마이홈): 공급 정보 목록 + 우리 안내 문구(입력 전에 뺌). 서류 · 방법 칸 없음
 *  - STARTUP 창업 공고(K-Startup): 본문 한 덩어리에서 자격 · 서류 · 방법을 찾음
 *  - RECRUIT 채용 공고(잡알리오 · 지방공공기관): 본문에서 지원 자격 · 결격 사유 · 서류를 찾음. 금액 칸 없음
 */
public enum PromptKind {

    POLICY("prompt-policy.md"),
    HOUSING("prompt-housing.md"),
    STARTUP("prompt-startup.md"),
    RECRUIT("prompt-recruit.md");

    private final String resource;

    PromptKind(String resource) {
        this.resource = resource;
    }

    /** src/main/resources/guide/ 안의 파일 이름. */
    public String resource() {
        return resource;
    }

    public static PromptKind of(Source source) {
        return switch (source) {
            case YOUTH -> POLICY;
            case MYHOME -> HOUSING;
            case KSTARTUP -> STARTUP;
            case ALIO, CLEANEYE -> RECRUIT;
        };
    }

    /** DB 의 source 칼럼 값으로 찾는다. 모르는 값이면 Source.fromCode 가 예외를 던진다. */
    public static PromptKind ofCode(String sourceCode) {
        return of(Source.fromCode(sourceCode));
    }
}
