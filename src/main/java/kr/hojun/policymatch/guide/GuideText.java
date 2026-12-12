package kr.hojun.policymatch.guide;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import kr.hojun.policymatch.normalize.ServiceNotes;
import org.springframework.web.util.HtmlUtils;

/**
 * AI 가 받는 원문 글을 만든다 (D-039 · D-042 ②). 정규화 함수 1개 + 정규화기 안내 문구 빼기.
 *
 * 기준 구현은 scripts/guide-gold-build.py 의 normalize() · strip_service_notes() 다.
 * 12/11 정답 세트의 근거가 그 함수로 검사를 통과했으므로, 12/13 검증기(Java)도 같은 글을 봐야 채점이 공정하다.
 * 같은 결과인지는 GuideTextTest 가 스냅숏 21건으로 확인한다(파이썬 결과 파일과 한 글자씩 비교).
 *
 * 정규화가 필요한 이유(12/11 측정): 원문에 글자 그대로의 \n · \t · \" (역슬래시 + 글자), HTML 기호(&middot;),
 * 가운뎃점 변형(ㆍ ･)이 섞여 있다. 그대로 두면 AI 가 근거를 복사해도 원문과 글자가 달라 근거 일치 검사에서 떨어진다.
 */
public final class GuideText {

    /** 가운뎃점 변형 5가지 → '·' (파이썬 DOTS 와 같음). */
    private static final String DOT_VARIANTS = "‧ㆍ･∙・";

    private static final Set<String> EXCLUDED = Set.copyOf(ServiceNotes.AI_EXCLUDED_LINES);

    private GuideText() {
    }

    /**
     * 원문 정규화. 순서까지 파이썬과 같다.
     *  1. 글자 그대로의 \" → "  ·  \r → 없앰  ·  \n → 줄바꿈  ·  \t → 공백, 진짜 \r 도 없앰
     *  2. HTML 기호를 두 번 푼다(&amp;middot; 처럼 두 번 감싼 것까지)
     *  3. 가운뎃점 변형 → '·'
     *  4. 앞뒤 공백 제거(파이썬 str.strip() 과 같은 공백 기준)
     */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String t = text.replace("\\\"", "\"")
                .replace("\\r", "")
                .replace("\\n", "\n")
                .replace("\\t", " ")
                .replace("\r", "");
        t = HtmlUtils.htmlUnescape(HtmlUtils.htmlUnescape(t));
        StringBuilder out = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            out.append(DOT_VARIANTS.indexOf(c) >= 0 ? '·' : c);
        }
        return strip(out.toString());
    }

    /** 정규화한 원문에서 ServiceNotes 와 똑같은 줄을 뺀다(줄 앞뒤 공백 무시). */
    public static Stripped stripServiceNotes(String text) {
        List<String> kept = new ArrayList<>();
        int removed = 0;
        for (String line : normalize(text).split("\n", -1)) {
            if (EXCLUDED.contains(strip(line))) {
                removed++;
            } else {
                kept.add(line);
            }
        }
        return new Stripped(strip(String.join("\n", kept)), removed);
    }

    /** AI 가 받는 원문 칸 = 정규화 + 정규화기 안내 문구 제거. */
    public static String aiInput(String text) {
        return stripServiceNotes(text).text();
    }

    /** 문자 수(파이썬 len 과 같게 코드 포인트로 센다). */
    static int length(String text) {
        return text.codePointCount(0, text.length());
    }

    /**
     * 파이썬 str.strip() 과 같은 기준의 앞뒤 공백 제거.
     * 자바 String.strip() 은 줄바꿈 없는 공백(U+00A0, &amp;nbsp; 를 풀면 생김)을 공백으로 보지 않아 결과가 달라진다.
     */
    static String strip(String s) {
        int start = 0;
        int end = s.length();
        while (start < end && isPythonSpace(s.charAt(start))) {
            start++;
        }
        while (end > start && isPythonSpace(s.charAt(end - 1))) {
            end--;
        }
        return s.substring(start, end);
    }

    private static boolean isPythonSpace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\u0085';
    }

    /** 안내 문구를 뺀 글과 뺀 줄 수. */
    public record Stripped(String text, int removedLines) {
    }
}
