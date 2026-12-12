package kr.hojun.policymatch.guide;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 정책 1건의 원문 칸들을 AI 에 보낼 글 하나로 묶는다 (D-039 · D-041 ②).
 *
 * 모양: 칸마다 "[칸 이름]" 한 줄 + 원문, 칸 사이는 빈 줄. 빈 칸(2글자 미만)은 넣지 않는다.
 * 기준 구현: scripts/guide-ai-input.py 의 build() — 결과가 같은지 GuideTextTest 가 확인한다.
 *
 *  - 공개 원문만 보낸다. 사용자 입력(나이 · 소득 · 지역)은 이 글에 들어갈 길이 없다(D-041 ②).
 *  - 나이 · 지역 숫자 칸(min_age · max_age · 지역 코드)은 보내지 않는다. 매칭이 이미 거르므로 가이드 칸에 쓰지 않는다(정답 규칙 4).
 *  - 신청 주소 · 참고 주소도 보낸다. 온통청년 '신청 주소'는 기관이 등록한 신청 사이트라 신청 방식 ONLINE 의 근거가 된다(정답 칸 기준).
 */
public final class GuideInput {

    /** 보낼 칸(policy 테이블 칼럼)과 AI 가 보는 이름. 순서는 정답 문서(docs/guide-gold/{id}.md)와 같다. */
    public static final List<Field> FIELDS = List.of(
            new Field("title", "제목"),
            new Field("supervising_org", "주관 기관"),
            new Field("apply_period_text", "신청 기간"),
            new Field("apply_url", "신청 주소"),
            new Field("ref_url", "참고 주소"),
            new Field("description", "정책 설명"),
            new Field("support_content", "지원 내용"),
            new Field("apply_method", "신청 방법"),
            new Field("required_documents", "제출 서류"),
            new Field("extra_qualification", "추가 자격"),
            new Field("etc_matters", "기타"),
            new Field("earn_etc_cn", "소득 기타 조건"));

    private GuideInput() {
    }

    /** columns: 칼럼 이름 → 원문 값(없으면 null 또는 빠짐). */
    public static String build(Map<String, String> columns) {
        List<String> blocks = new ArrayList<>();
        for (Field f : FIELDS) {
            String value = GuideText.aiInput(columns.get(f.column()));
            if (GuideText.length(value) < 2) {
                continue;
            }
            blocks.add("[" + f.label() + "]\n" + value);
        }
        return String.join("\n\n", blocks);
    }

    public record Field(String column, String label) {
    }
}
