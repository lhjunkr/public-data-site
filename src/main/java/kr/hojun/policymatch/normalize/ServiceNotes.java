package kr.hojun.policymatch.normalize;

import java.util.List;

/**
 * 찾아가 정규화기가 원문에 덧붙이는 안내 문구 (D-042 ②).
 *
 * 화면에는 그대로 보이지만 기관이 쓴 원문이 아니다. 그래서 AI 입력에서는 줄 단위로 뺀다(guide.GuideText).
 * 빼지 않으면 AI 가 우리 문장을 원문 근거로 착각할 수 있다(12/11 정답 작성 중 발견: 정답 20개 중 6개에 섞여 있었음).
 *
 * 문구는 이 클래스 한 곳에만 적는다. 정규화기(만드는 쪽)와 AI 입력(빼는 쪽)이 모두 이 상수를 참조하므로
 * 한쪽만 고쳐서 빼기가 조용히 실패하는 일이 없다.
 * 기준 구현: scripts/guide-gold-build.py 의 SERVICE_NOTES — 같은 5줄인지 GuideTextTest 가 확인한다.
 */
public final class ServiceNotes {

    /** 마이홈 extra_qualification 전체, support_content 첫 줄("안내: " + 이 문구). */
    public static final String MYHOME_QUALIFICATION =
            "입주 자격(나이 · 소득 · 자산 · 무주택 여부 등)은 모집공고문에서 확인해야 합니다.";
    public static final String MYHOME_QUALIFICATION_LABEL = "안내";

    /** 마이홈 support_content 금액 아래 줄("금액 안내: " + 이 문구). 원본에는 어느 주택형의 금액인지 나와 있지 않다. */
    public static final String MYHOME_AMOUNT =
            "금액은 마이홈이 제공하는 값이며, 주택형(면적)에 따라 다를 수 있으니 모집공고문에서 확인하십시오.";
    public static final String MYHOME_AMOUNT_LABEL = "금액 안내";

    /** 잡알리오 support_content 한 줄. 전형 안내 원본에는 담당자 연락처가 섞여 있어 넣지 않고 원문을 보라고 안내한다. */
    public static final String ALIO_PROCESS_LABEL = "전형 절차 · 문의";
    public static final String ALIO_PROCESS = "잡알리오 공고 원문에서 확인";

    /** 클린아이 support_content 한 줄. 접수 방법 · 문의처 원본에는 담당 메일 · 전화가 섞여 있다. */
    public static final String CLEANEYE_PROCESS_LABEL = "접수 방법 · 문의";
    public static final String CLEANEYE_PROCESS = "클린아이 공고 원문에서 확인";

    /**
     * AI 입력에서 뺄 줄. 정규화기가 만드는 모양 그대로("라벨: 문구" 또는 문구만).
     * 줄의 앞뒤 공백을 뺀 전체가 같을 때만 뺀다 — 기관 원문 안에 비슷한 문장이 있어도 지우지 않기 위해서다.
     */
    public static final List<String> AI_EXCLUDED_LINES = List.of(
            MYHOME_QUALIFICATION,
            MYHOME_QUALIFICATION_LABEL + ": " + MYHOME_QUALIFICATION,
            MYHOME_AMOUNT_LABEL + ": " + MYHOME_AMOUNT,
            ALIO_PROCESS_LABEL + ": " + ALIO_PROCESS,
            CLEANEYE_PROCESS_LABEL + ": " + CLEANEYE_PROCESS);

    private ServiceNotes() {
    }
}
